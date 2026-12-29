package app.mimic.vpn.ui.model

import androidx.annotation.StringRes
import androidx.compose.ui.graphics.Color
import app.mimic.vpn.R
import app.mimic.vpn.core.model.Protocol
import app.mimic.vpn.ui.theme.MimicPalette

enum class ProtocolGlyph { WDTT, QWDTT, CSQTT, ROVS, SOAR, JOREY, MRTT, TOTS_VB, TOTS_MAX }

data class ProtocolUiInfo(
    @StringRes val labelRes: Int,
    @StringRes val tagRes: Int,
    @StringRes val descRes: Int,
    @StringRes val maskRes: Int,
    val tintDark: Color,
    val tintLight: Color,
    val glyph: ProtocolGlyph,
    val coreName: String,
    val coreTag: String,
)

fun Protocol.ui(): ProtocolUiInfo = when (this) {
    Protocol.WDTT -> ProtocolUiInfo(
        labelRes = R.string.protocol_wdtt,
        tagRes = R.string.protocol_meta_wdtt_tag,
        descRes = R.string.protocol_meta_wdtt_desc,
        maskRes = R.string.protocol_meta_wdtt_mask,
        tintDark = Color(0xFFC9F45B),
        tintLight = Color(0xFF557F08),
        glyph = ProtocolGlyph.WDTT,
        coreName = "wdtt-core (WDTT Plus)",
        coreTag = "wdtt",
    )
    Protocol.QWDTT -> ProtocolUiInfo(
        labelRes = R.string.protocol_qwdtt,
        tagRes = R.string.protocol_meta_qwdtt_tag,
        descRes = R.string.protocol_meta_qwdtt_desc,
        maskRes = R.string.protocol_meta_qwdtt_mask,
        tintDark = Color(0xFF7EE0E0),
        tintLight = Color(0xFF0B6E6E),
        glyph = ProtocolGlyph.QWDTT,
        coreName = "qwdtt-core",
        coreTag = "qwdtt",
    )
    Protocol.CSQTT -> ProtocolUiInfo(
        labelRes = R.string.protocol_csqtt,
        tagRes = R.string.protocol_meta_csqtt_tag,
        descRes = R.string.protocol_meta_csqtt_desc,
        maskRes = R.string.protocol_meta_csqtt_mask,
        tintDark = Color(0xFF8CC8FF),
        tintLight = Color(0xFF1D5FA8),
        glyph = ProtocolGlyph.CSQTT,
        coreName = "csqtt-core",
        coreTag = "csqtt",
    )
    Protocol.ROVS -> ProtocolUiInfo(
        labelRes = R.string.protocol_rovs,
        tagRes = R.string.protocol_meta_rovs_tag,
        descRes = R.string.protocol_meta_rovs_desc,
        maskRes = R.string.protocol_meta_rovs_mask,
        tintDark = Color(0xFFC6B6FF),
        tintLight = Color(0xFF5B45B8),
        glyph = ProtocolGlyph.ROVS,
        coreName = "libclient-android (RoVS)",
        coreTag = "rovs",
    )
    Protocol.SOAR -> ProtocolUiInfo(
        labelRes = R.string.protocol_soar,
        tagRes = R.string.protocol_meta_soar_tag,
        descRes = R.string.protocol_meta_soar_desc,
        maskRes = R.string.protocol_meta_soar_mask,
        tintDark = Color(0xFFF2D08A),
        tintLight = Color(0xFF8A6410),
        glyph = ProtocolGlyph.SOAR,
        coreName = "soar-client",
        coreTag = "soar",
    )
    Protocol.JOREY -> ProtocolUiInfo(
        labelRes = R.string.protocol_jorey,
        tagRes = R.string.protocol_meta_jorey_tag,
        descRes = R.string.protocol_meta_jorey_desc,
        maskRes = R.string.protocol_meta_jorey_mask,
        tintDark = Color(0xFF7FE3B0),
        tintLight = Color(0xFF12774F),
        glyph = ProtocolGlyph.JOREY,
        coreName = "jorey-client",
        coreTag = "jorey",
    )
    Protocol.MRTT -> ProtocolUiInfo(
        labelRes = R.string.protocol_mrtt,
        tagRes = R.string.protocol_meta_mrtt_tag,
        descRes = R.string.protocol_meta_mrtt_desc,
        maskRes = R.string.protocol_meta_mrtt_mask,
        tintDark = Color(0xFFFF9EC4),
        tintLight = Color(0xFFA63A6B),
        glyph = ProtocolGlyph.MRTT,
        coreName = "mrtt-core",
        coreTag = "mrtt",
    )
    Protocol.TOTS_VB_CHAT -> ProtocolUiInfo(
        labelRes = R.string.protocol_tots_vb_chat,
        tagRes = R.string.protocol_meta_tots_vb_chat_tag,
        descRes = R.string.protocol_meta_tots_vb_chat_desc,
        maskRes = R.string.protocol_meta_tots_vb_chat_mask,
        tintDark = Color(0xFFFFB27A),
        tintLight = Color(0xFFA65412),
        glyph = ProtocolGlyph.TOTS_VB,
        coreName = "libtots.so",
        coreTag = "tots",
    )
    Protocol.TOTS_VK_WORKSPACE_MAX -> ProtocolUiInfo(
        labelRes = R.string.protocol_tots_vk_workspace_max,
        tagRes = R.string.protocol_meta_tots_vk_workspace_max_tag,
        descRes = R.string.protocol_meta_tots_vk_workspace_max_desc,
        maskRes = R.string.protocol_meta_tots_vk_workspace_max_mask,
        tintDark = Color(0xFFFF8E7A),
        tintLight = Color(0xFFB23A2A),
        glyph = ProtocolGlyph.TOTS_MAX,
        coreName = "libtots.so",
        coreTag = "tots",
    )
}

fun ProtocolUiInfo.tintColor(palette: MimicPalette): Color =
    if (palette.isDark) tintDark else tintLight

fun ProtocolUiInfo.softColor(palette: MimicPalette): Color =
    tintDark.copy(alpha = if (palette.isDark) 0.14f else 0.26f)
