// SPDX-License-Identifier: Apache-2.0
//
// Mimic protocol core. Adapted from the LaLune project's Core/Jorey wrapper
// (Apache-2.0, Copyright 2026 The LaLune Project Authors).
//
// Reads a `jorey://` link from stdin, starts the embedded Jorey SOCKS5
// client on an ephemeral loopback port, health-checks it with a SOCKS5
// CONNECT, and then serves a TUN file descriptor handed over by the Android
// app through an abstract unix socket (pull handoff: the app listens, this
// process connects and receives the fd via SCM_RIGHTS). Secrets from the
// link (psk, seed, caPem) are never printed.

use std::{
    ffi::{CString, c_char, c_void},
    io::{BufRead, Read},
    net::SocketAddr,
    ptr::NonNull,
    time::Duration,
};

use anyhow::{Context, Result, ensure};
use base64::{
    Engine as _,
    engine::general_purpose::{URL_SAFE, URL_SAFE_NO_PAD},
};
use serde_json::{Value, json};
use tokio::{
    io::{AsyncReadExt, AsyncWriteExt},
    net::TcpStream,
    time::timeout,
};
use tun2proxy::{ArgDns, Args, CancellationToken};

use jorey as _;

#[cfg(target_os = "android")]
mod android;

#[cfg(not(target_os = "android"))]
compile_error!("mimic-jorey is built for Android targets only");

const MTU: u16 = 1400;
const MAX_PROFILE_LINE: u64 = ("jorey://".len() + 32_768 + 1) as u64;

unsafe extern "C" {
    fn jorey_client_start(configuration: *const c_char) -> *mut c_void;
    fn jorey_client_stop(client: *mut c_void);
}

struct Proxy(NonNull<c_void>);

impl Proxy {
    fn start(profile: &Value, socks: SocketAddr) -> Result<Self> {
        let config = CString::new(
            json!({
                "socks": socks,
                "kcp": "127.0.0.1:0",
                "wss": profile["wss"],
                "https": profile["https"],
                "tls_name": profile["tlsName"],
                "seed": profile["seed"],
                "ca_pem": profile["caPem"],
                "psk": profile["psk"],
                "key_id": profile["clientId"],
            })
            .to_string(),
        )?;
        // Jorey parses and copies the JSON before returning its client handle.
        NonNull::new(unsafe { jorey_client_start(config.as_ptr()) })
            .map(Self)
            .context("could not start Jorey")
    }
}

impl Drop for Proxy {
    fn drop(&mut self) {
        unsafe { jorey_client_stop(self.0.as_ptr()) };
    }
}

fn read_profile() -> Result<Value> {
    let mut line = Vec::new();
    std::io::stdin()
        .lock()
        .take(MAX_PROFILE_LINE)
        .read_until(b'\n', &mut line)?;
    ensure!(
        line.pop() == Some(b'\n'),
        "missing or oversized Jorey profile"
    );
    let link = std::str::from_utf8(&line)?.trim();
    let (scheme, encoded) = link.split_once("://").context("expected jorey://")?;
    ensure!(scheme.eq_ignore_ascii_case("jorey"), "expected jorey://");
    let payload = URL_SAFE_NO_PAD
        .decode(encoded)
        .or_else(|_| URL_SAFE.decode(encoded))?;
    let profile: Value = serde_json::from_slice(&payload)?;
    ensure!(profile["version"] == 1, "unsupported Jorey profile version");
    Ok(profile)
}

fn endpoint(profile: &Value, key: &str) -> Result<SocketAddr> {
    let address: SocketAddr = profile[key]
        .as_str()
        .context("missing Jorey endpoint")?
        .parse()?;
    ensure!(address.port() != 0, "invalid Jorey endpoint port");
    Ok(address)
}

async fn check_proxy(socks: SocketAddr) -> Result<()> {
    // Successful CONNECT confirms the issued PSK and the remote TCP path.
    let mut stream = TcpStream::connect(socks).await?;
    stream.write_all(&[5, 1, 0]).await?;
    let mut method = [0; 2];
    stream.read_exact(&mut method).await?;
    ensure!(method == [5, 0], "Jorey SOCKS negotiation failed");
    stream
        .write_all(&[5, 1, 0, 1, 1, 1, 1, 1, 1, 187])
        .await?;
    let mut reply = [0; 4];
    stream.read_exact(&mut reply).await?;
    ensure!(reply[..2] == [5, 0], "Jorey server rejected the connection");
    // SOCKS replies carry a bound address and port even for a health check.
    let address_len = match reply[3] {
        1 => 4,
        3 => stream.read_u8().await? as usize,
        4 => 16,
        _ => anyhow::bail!("invalid Jorey SOCKS response"),
    };
    let mut address_and_port = [0; 257];
    stream
        .read_exact(&mut address_and_port[..address_len + 2])
        .await?;
    stream.shutdown().await?;
    Ok(())
}

#[tokio::main]
async fn main() -> Result<()> {
    let profile = read_profile()?;
    // Validation only: Jorey dials these endpoints itself.
    endpoint(&profile, "wss")?;
    endpoint(&profile, "https")?;
    let mut options = std::env::args().skip(1);
    let first = options.next();
    let check_only = first.as_deref() == Some("--check");

    // Closing stdin cancels the wrapper: the app stops the core by closing
    // the pipe it wrote the link to.
    let shutdown = CancellationToken::new();
    if !check_only {
        let stop = shutdown.clone();
        std::thread::spawn(move || {
            let _ = std::io::copy(&mut std::io::stdin().lock(), &mut std::io::sink());
            stop.cancel();
        });
    }

    let socks = std::net::TcpListener::bind("127.0.0.1:0")?.local_addr()?;
    let _proxy = Proxy::start(&profile, socks)?;
    tokio::select! {
        _ = shutdown.cancelled() => return Ok(()),
        result = timeout(Duration::from_secs(20), check_proxy(socks)) => result.context("Jorey connection timed out")??,
    }
    if check_only {
        println!("JOREY_PROXY_READY");
        return Ok(());
    }

    let mut args = Args::default();
    args.proxy = format!("socks5://{socks}").parse()?;
    args.dns = ArgDns::OverTcp;
    args.dns_addr = "1.1.1.1".parse()?;
    // Only IPv4 is routed over the TUN. Filter AAAA in DNS replies so
    // applications use the working TCP route through SOCKS5.
    args.ipv6_enabled = false;

    android::tunnel(
        args,
        &first.context("missing VPN descriptor socket")?,
        shutdown,
    )
    .await
}
