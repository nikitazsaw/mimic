package app.mimic.vpn.core.model

import androidx.annotation.StringRes
import app.mimic.vpn.R

enum class Protocol(
    val id: String,
    @StringRes val titleRes: Int,
    @StringRes val summaryRes: Int,
) {
    WDTT("wdtt", R.string.protocol_wdtt, R.string.protocol_wdtt_summary),
    QWDTT("qwdtt", R.string.protocol_qwdtt, R.string.protocol_qwdtt_summary),
    CSQTT("csqtt", R.string.protocol_csqtt, R.string.protocol_csqtt_summary),
    ROVS("rovs", R.string.protocol_rovs, R.string.protocol_rovs_summary),
    SOAR("soar", R.string.protocol_soar, R.string.protocol_soar_summary),
    JOREY("jorey", R.string.protocol_jorey, R.string.protocol_jorey_summary),
    MRTT("mrtt", R.string.protocol_mrtt, R.string.protocol_mrtt_summary),
    TOTS_VB_CHAT("tots-vb-chat", R.string.protocol_tots_vb_chat, R.string.protocol_tots_vb_chat_summary),
    TOTS_VK_WORKSPACE_MAX(
        "tots-vk-workspace-max",
        R.string.protocol_tots_vk_workspace_max,
        R.string.protocol_tots_vk_workspace_max_summary,
    );

    companion object {
        val DEFAULT = WDTT

        fun fromId(id: String?): Protocol? = entries.firstOrNull { it.id == id }
    }
}
