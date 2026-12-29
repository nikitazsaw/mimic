package app.mimic.vpn.ui.model

data class ToastState(
    val id: Long,
    val text: String,
)

sealed interface MimicDialog {
    data class DeleteProfile(val profileId: String) : MimicDialog
    data object ResetSettings : MimicDialog
}
