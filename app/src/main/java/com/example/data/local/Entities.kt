package com.example.data.local

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation

const val DEFAULT_SECOND_SPACE_ID = "space_second_default"

@Entity(tableName = "virtual_spaces")
data class VirtualSpaceEntity(
    @PrimaryKey val spaceId: String,
    val spaceName: String,
    val subtitle: String = "Không gian cô lập dữ liệu",
    val accentHex: Long = 0xFF00E5FF,
    val processSlotIndex: Int = 0,
    val isolatedProcessPid: Int = 0,
    val isOsIsolatedVerified: Boolean = false,
    val isolatedToken: String = "",
    val pinHash: String? = null,
    val autoConnectVpn: Boolean = false,
    val boundVpnIp: String? = null,
    val boundVpnCountry: String? = null,
    val boundVpnCountryShort: String? = null,
    val boundVpnHost: String? = null,
    val boundVpnPort: Int? = null,
    val boundVpnProto: String? = null,
    val blockThirdPartyCookies: Boolean = true,
    val blockWebRtcLeak: Boolean = true,
    val dnsShieldEnabled: Boolean = true,
    val fingerprintShieldEnabled: Boolean = true,
    val geoLocaleSyncEnabled: Boolean = true,
    val geoCountryCode: String = "AUTO",
    val preferredDevicePreset: String = "GALAXY_S25_ULTRA",
    val isActive: Boolean = false,
    val spaceBytes: Long = 0L,
    val createdAt: Long = System.currentTimeMillis(),
    val lastEnteredAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "space_tasks",
    foreignKeys = [
        ForeignKey(
            entity = VirtualSpaceEntity::class,
            parentColumns = ["spaceId"],
            childColumns = ["spaceId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("spaceId")]
)
data class SpaceTaskEntity(
    @PrimaryKey val taskId: String,
    val spaceId: String,
    val title: String,
    val description: String = "",
    val taskType: String = "CUSTOM_NOTE",
    val targetAppName: String? = null,
    val targetPackageName: String? = null,
    val targetLaunchUrl: String? = null,
    val status: String = "PENDING",
    val priority: Int = 1,
    val isAutoExecutable: Boolean = true,
    val createdByAgent: Boolean = true,
    val lastRunSummary: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val completedAt: Long? = null
)

@Entity(tableName = "cloned_apps")
data class ClonedAppEntity(
    @PrimaryKey val appId: String,
    val spaceId: String = DEFAULT_SECOND_SPACE_ID,
    val blueprintKey: String,
    val displayName: String,
    val packageName: String,
    val launchUrl: String,
    val versionName: String = "",
    val apkSizeBytes: Long = 0L,
    val iconPath: String = "",
    val accentHex: Long,
    val partitionRootPath: String,
    val isolatedSlotIndex: Int = 0,
    val isolatedProcessPid: Int = 0,
    val isOsIsolatedVerified: Boolean = false,
    val signingDigestShort: String = "",
    val isolatedToken: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val activeProfileId: String = ""
)

@Entity(
    tableName = "container_profiles",
    foreignKeys = [
        ForeignKey(
            entity = ClonedAppEntity::class,
            parentColumns = ["appId"],
            childColumns = ["appId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("appId")]
)
data class ContainerProfileEntity(
    @PrimaryKey val profileId: String,
    val appId: String,
    val profileName: String,
    val aliasHandle: String,
    val categoryLabel: String = "Cá nhân",
    val partitionSuffix: String,
    val avatarColorHex: Long,
    val userAgentPreset: String,
    val boundVpnIp: String? = null,
    val boundVpnCountry: String? = null,
    val boundVpnCountryShort: String? = null,
    val boundVpnHost: String? = null,
    val boundVpnPort: Int? = null,
    val boundVpnProto: String? = null,
    val blockThirdPartyCookies: Boolean = true,
    val blockWebRtcLeak: Boolean = true,
    val dnsShieldEnabled: Boolean = true,
    val fingerprintShieldEnabled: Boolean = true,
    val geoLocaleSyncEnabled: Boolean = true,
    val geoCountryCode: String = "AUTO",
    val autoWipeOnExit: Boolean = false,
    val pinHash: String? = null,
    val isActive: Boolean = false,
    val lastSwitchedAt: Long = System.currentTimeMillis(),
    val partitionBytes: Long = 0L,
    val cacheBytes: Long = 0L,
    val notes: String = ""
)

data class ClonedAppWithProfiles(
    @Embedded val app: ClonedAppEntity,
    @Relation(
        parentColumn = "appId",
        entityColumn = "appId"
    )
    val profiles: List<ContainerProfileEntity>
)

@Entity(tableName = "vpn_servers")
data class VpnServerEntity(
    @PrimaryKey val ip: String,
    val hostName: String,
    val score: Long,
    val pingMs: Int,
    val speedMbps: Double,
    val countryLong: String,
    val countryShort: String,
    val numSessions: Int,
    val uptimeSeconds: Long,
    val totalUsers: Long,
    val logType: String,
    val operatorName: String,
    val message: String,
    val ovpnPort: Int,
    val ovpnProto: String,
    val ovpnCipher: String,
    val ovpnConfigDecoded: String,
    val fetchedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "facebook_accounts",
    indices = [Index("spaceId"), Index("profileId")]
)
data class FacebookAccountEntity(
    @PrimaryKey val accountId: String,
    val spaceId: String,
    val appId: String,
    val profileId: String,
    val uid: String = "",
    val password: String = "",
    val email: String = "",
    val twoFactorSecret: String = "",
    val cookieString: String = "",
    val configSpec: String = "",
    val displayName: String = "",
    val status: String = "LIVE",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "ai_agents")
data class AiAgentEntity(
    @PrimaryKey val agentId: String,
    val agentName: String,
    val roleDescription: String,
    val provider: String, // "Groq", "OpenAI GPT-4", "OpenRouter", "Z.ai GLM 4.6", "DeepSeek", "Custom REST API"
    val apiKey: String,
    val endpointUrl: String,
    val modelName: String,
    val systemPrompt: String,
    val isActive: Boolean = true,
    val isAutoFillAssigned: Boolean = false,
    val canAutoFillPersona: Boolean = true,
    val canAutoFillOtp: Boolean = true,
    val canSolveCaptcha: Boolean = true,
    val canHandleCheckpoint282: Boolean = true,
    val canAutoTapAndDrag: Boolean = true,
    val autoStepDelayMs: Long = 1800L,
    val autoSubmitForms: Boolean = true,
    val customBirthdayDdMmYyyy: String = "",
    val maxVisionRetries: Int = 6,
    val createdAt: Long = System.currentTimeMillis()
)
