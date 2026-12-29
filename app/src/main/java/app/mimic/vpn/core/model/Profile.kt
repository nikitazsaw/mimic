package app.mimic.vpn.core.model

data class Profile(
    val id: String,
    val name: String,
    val protocol: Protocol,
    val config: String = "",
    val createdAt: Long = 0L,
)
