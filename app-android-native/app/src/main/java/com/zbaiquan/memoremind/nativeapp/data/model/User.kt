package com.zbaiquan.memoremind.nativeapp.data.model

/** 当前登录用户 */
data class UserInfo(
    val id: Long,
    val username: String,
    val email: String,
    val isAdmin: Boolean,
    val isVerified: Boolean,
    val isActive: Boolean,
) {
    companion object {
        fun fromJson(json: Map<String, Any?>): UserInfo = UserInfo(
            id = (json["id"] as? Number)?.toLong() ?: 0,
            username = (json["username"] ?: "").toString(),
            email = (json["email"] ?: "").toString(),
            isAdmin = json["is_admin"] == true,
            isVerified = json["is_verified"] == true,
            isActive = json["is_active"] == true,
        )

        fun toJson(user: UserInfo): Map<String, Any?> = mapOf(
            "id" to user.id,
            "username" to user.username,
            "email" to user.email,
            "is_admin" to user.isAdmin,
            "is_verified" to user.isVerified,
            "is_active" to user.isActive,
        )
    }
}

/** 注册/验证相关配置（无需登录） */
data class AuthConfig(
    val allowPublicRegistration: Boolean,
    val requireEmailVerification: Boolean,
) {
    companion object {
        fun fromJson(json: Map<String, Any?>): AuthConfig = AuthConfig(
            allowPublicRegistration = json["allow_public_registration"] == true,
            requireEmailVerification = json["require_email_verification"] == true,
        )
    }
}

/** 注册结果：可能直接返回令牌，也可能需要邮箱验证 */
data class RegisterResult(
    val needVerify: Boolean,
    val token: String?,
    val message: String?,
)
