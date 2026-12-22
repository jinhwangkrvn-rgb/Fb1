package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface VirtualSpaceDao {
    @Query("SELECT * FROM virtual_spaces ORDER BY createdAt ASC")
    fun observeAllSpaces(): Flow<List<VirtualSpaceEntity>>

    @Query("SELECT * FROM virtual_spaces ORDER BY createdAt ASC")
    suspend fun getAllSpacesOnce(): List<VirtualSpaceEntity>

    @Query("SELECT * FROM virtual_spaces WHERE spaceId = :spaceId LIMIT 1")
    suspend fun getSpaceById(spaceId: String): VirtualSpaceEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSpace(space: VirtualSpaceEntity)

    @Update
    suspend fun updateSpace(space: VirtualSpaceEntity)

    @Query("UPDATE virtual_spaces SET isActive = 0")
    suspend fun deactivateAllSpaces()

    @Query("UPDATE virtual_spaces SET isActive = 1, lastEnteredAt = :timestamp WHERE spaceId = :spaceId")
    suspend fun activateSpace(spaceId: String, timestamp: Long)

    @Query("UPDATE virtual_spaces SET spaceBytes = :bytes WHERE spaceId = :spaceId")
    suspend fun updateSpaceBytes(spaceId: String, bytes: Long)

    @Query("UPDATE virtual_spaces SET pinHash = :pinHash WHERE spaceId = :spaceId")
    suspend fun updateSpacePin(spaceId: String, pinHash: String?)

    @Query(
        """
        UPDATE virtual_spaces
        SET boundVpnIp = :ip,
            boundVpnCountry = :country,
            boundVpnCountryShort = :countryShort,
            boundVpnHost = :host,
            boundVpnPort = :port,
            boundVpnProto = :proto
        WHERE spaceId = :spaceId
        """
    )
    suspend fun bindVpnToSpace(
        spaceId: String,
        ip: String?,
        country: String?,
        countryShort: String?,
        host: String?,
        port: Int?,
        proto: String?
    )

    @Query(
        """
        UPDATE virtual_spaces
        SET preferredDevicePreset = :devicePreset,
            blockThirdPartyCookies = :blockThirdPartyCookies,
            blockWebRtcLeak = :blockWebRtcLeak,
            dnsShieldEnabled = :dnsShieldEnabled,
            fingerprintShieldEnabled = :fingerprintShieldEnabled
        WHERE spaceId = :spaceId
        """
    )
    suspend fun updateSpaceDeviceAndShield(
        spaceId: String,
        devicePreset: String,
        blockThirdPartyCookies: Boolean,
        blockWebRtcLeak: Boolean,
        dnsShieldEnabled: Boolean,
        fingerprintShieldEnabled: Boolean
    )

    @Query(
        """
        UPDATE virtual_spaces
        SET geoLocaleSyncEnabled = :geoLocaleSyncEnabled,
            geoCountryCode = :geoCountryCode
        WHERE spaceId = :spaceId
        """
    )
    suspend fun updateSpaceGeoLocale(
        spaceId: String,
        geoLocaleSyncEnabled: Boolean,
        geoCountryCode: String
    )

    @Query("DELETE FROM virtual_spaces WHERE spaceId = :spaceId")
    suspend fun deleteSpaceById(spaceId: String)

    @Transaction
    suspend fun switchActiveSpaceAtomically(
        spaceId: String,
        timestamp: Long = System.currentTimeMillis()
    ) {
        deactivateAllSpaces()
        activateSpace(spaceId, timestamp)
    }
}

@Dao
interface ClonedAppDao {
    @Transaction
    @Query("SELECT * FROM cloned_apps ORDER BY createdAt DESC")
    fun observeAppsWithProfiles(): Flow<List<ClonedAppWithProfiles>>

    @Transaction
    @Query("SELECT * FROM cloned_apps WHERE spaceId = :spaceId ORDER BY createdAt DESC")
    fun observeAppsForSpace(spaceId: String): Flow<List<ClonedAppWithProfiles>>

    @Transaction
    @Query("SELECT * FROM cloned_apps WHERE appId = :appId LIMIT 1")
    fun observeAppWithProfiles(appId: String): Flow<ClonedAppWithProfiles?>

    @Query("SELECT * FROM cloned_apps WHERE appId = :appId LIMIT 1")
    suspend fun getAppById(appId: String): ClonedAppEntity?

    @Query("SELECT * FROM cloned_apps WHERE spaceId = :spaceId")
    suspend fun getAppsInSpaceOnce(spaceId: String): List<ClonedAppEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertApp(app: ClonedAppEntity)

    @Transaction
    suspend fun insertAppWithProfile(
        profileDao: ContainerProfileDao,
        app: ClonedAppEntity,
        profile: ContainerProfileEntity
    ) {
        insertApp(app)
        profileDao.insertProfile(profile)
    }

    @Query("UPDATE cloned_apps SET activeProfileId = :profileId WHERE appId = :appId")
    suspend fun updateActiveProfileId(appId: String, profileId: String)

    @Query("DELETE FROM cloned_apps WHERE appId = :appId")
    suspend fun deleteAppById(appId: String)

    @Query("DELETE FROM cloned_apps WHERE spaceId = :spaceId")
    suspend fun deleteAppsForSpace(spaceId: String)
}

@Dao
interface ContainerProfileDao {
    @Query("SELECT * FROM container_profiles WHERE appId = :appId ORDER BY lastSwitchedAt DESC")
    fun observeProfilesForApp(appId: String): Flow<List<ContainerProfileEntity>>

    @Query("SELECT * FROM container_profiles WHERE profileId = :profileId LIMIT 1")
    suspend fun getProfileById(profileId: String): ContainerProfileEntity?

    @Query("SELECT * FROM container_profiles WHERE appId = :appId")
    suspend fun getProfilesForAppOnce(appId: String): List<ContainerProfileEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProfile(profile: ContainerProfileEntity)

    @Update
    suspend fun updateProfile(profile: ContainerProfileEntity)

    @Query("UPDATE container_profiles SET isActive = 0 WHERE appId = :appId")
    suspend fun deactivateAllProfilesForApp(appId: String)

    @Query("UPDATE container_profiles SET isActive = 1, lastSwitchedAt = :timestamp WHERE profileId = :profileId")
    suspend fun activateProfile(profileId: String, timestamp: Long)

    @Query("UPDATE container_profiles SET partitionBytes = :bytes WHERE profileId = :profileId")
    suspend fun updatePartitionBytes(profileId: String, bytes: Long)

    @Query("UPDATE container_profiles SET cacheBytes = :cacheBytes WHERE profileId = :profileId")
    suspend fun updateCacheBytes(profileId: String, cacheBytes: Long)

    @Query("UPDATE container_profiles SET pinHash = :pinHash WHERE profileId = :profileId")
    suspend fun updateProfilePin(profileId: String, pinHash: String?)

    @Query(
        """
        UPDATE container_profiles
        SET boundVpnIp = :ip,
            boundVpnCountry = :country,
            boundVpnCountryShort = :countryShort,
            boundVpnHost = :host,
            boundVpnPort = :port,
            boundVpnProto = :proto
        WHERE profileId = :profileId
        """
    )
    suspend fun bindVpnToProfile(
        profileId: String,
        ip: String?,
        country: String?,
        countryShort: String?,
        host: String?,
        port: Int?,
        proto: String?
    )

    @Query(
        """
        UPDATE container_profiles
        SET geoLocaleSyncEnabled = :geoLocaleSyncEnabled,
            geoCountryCode = :geoCountryCode
        WHERE profileId = :profileId
        """
    )
    suspend fun updateProfileGeoLocale(
        profileId: String,
        geoLocaleSyncEnabled: Boolean,
        geoCountryCode: String
    )

    @Query("DELETE FROM container_profiles WHERE profileId = :profileId")
    suspend fun deleteProfileById(profileId: String)

    @Transaction
    suspend fun switchProfileAtomically(
        appDao: ClonedAppDao,
        appId: String,
        targetProfileId: String,
        timestamp: Long = System.currentTimeMillis()
    ) {
        deactivateAllProfilesForApp(appId)
        activateProfile(targetProfileId, timestamp)
        appDao.updateActiveProfileId(appId, targetProfileId)
    }
}

@Dao
interface VpnServerDao {
    @Query("SELECT * FROM vpn_servers ORDER BY score DESC")
    fun observeAllServers(): Flow<List<VpnServerEntity>>

    @Query("SELECT * FROM vpn_servers WHERE ip = :ip LIMIT 1")
    suspend fun getServerByIp(ip: String): VpnServerEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(servers: List<VpnServerEntity>)

    @Query("DELETE FROM vpn_servers")
    suspend fun clearAll()

    @Transaction
    suspend fun replaceAll(servers: List<VpnServerEntity>) {
        clearAll()
        insertAll(servers)
    }
}

@Dao
interface SpaceTaskDao {
    @Query("SELECT * FROM space_tasks WHERE spaceId = :spaceId ORDER BY priority ASC, createdAt ASC")
    fun observeTasksForSpace(spaceId: String): Flow<List<SpaceTaskEntity>>

    @Query("SELECT * FROM space_tasks ORDER BY createdAt DESC")
    fun observeAllTasks(): Flow<List<SpaceTaskEntity>>

    @Query("SELECT * FROM space_tasks WHERE spaceId = :spaceId ORDER BY priority ASC, createdAt ASC")
    suspend fun getTasksForSpaceOnce(spaceId: String): List<SpaceTaskEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTask(task: SpaceTaskEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(tasks: List<SpaceTaskEntity>)

    @Query("UPDATE space_tasks SET status = :status, lastRunSummary = :summary, completedAt = :completedAt WHERE taskId = :taskId")
    suspend fun updateTaskStatus(
        taskId: String,
        status: String,
        summary: String,
        completedAt: Long?
    )

    @Query("DELETE FROM space_tasks WHERE taskId = :taskId")
    suspend fun deleteTaskById(taskId: String)

    @Query("DELETE FROM space_tasks WHERE spaceId = :spaceId")
    suspend fun deleteTasksForSpace(spaceId: String)
}

@Dao
interface FacebookAccountDao {
    @Query("SELECT * FROM facebook_accounts ORDER BY updatedAt DESC")
    fun observeAllAccounts(): Flow<List<FacebookAccountEntity>>

    @Query("SELECT * FROM facebook_accounts WHERE spaceId = :spaceId ORDER BY updatedAt DESC")
    fun observeAccountsForSpace(spaceId: String): Flow<List<FacebookAccountEntity>>

    @Query("SELECT * FROM facebook_accounts ORDER BY updatedAt DESC")
    suspend fun getAllAccountsOnce(): List<FacebookAccountEntity>

    @Query("SELECT * FROM facebook_accounts WHERE profileId = :profileId LIMIT 1")
    suspend fun getAccountByProfileId(profileId: String): FacebookAccountEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAccount(account: FacebookAccountEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(accounts: List<FacebookAccountEntity>)

    @Update
    suspend fun updateAccount(account: FacebookAccountEntity)

    @Query("DELETE FROM facebook_accounts WHERE accountId = :accountId")
    suspend fun deleteAccountById(accountId: String)

    @Query("DELETE FROM facebook_accounts WHERE profileId = :profileId")
    suspend fun deleteAccountByProfileId(profileId: String)

    @Query("DELETE FROM facebook_accounts WHERE spaceId = :spaceId")
    suspend fun deleteAccountsForSpace(spaceId: String)
}

@Dao
interface AiAgentDao {
    @Query("SELECT * FROM ai_agents ORDER BY createdAt ASC")
    fun observeAllAgents(): Flow<List<AiAgentEntity>>

    @Query("SELECT * FROM ai_agents ORDER BY createdAt ASC")
    suspend fun getAllAgentsOnce(): List<AiAgentEntity>

    @Query("SELECT * FROM ai_agents WHERE agentId = :agentId LIMIT 1")
    suspend fun getAgentById(agentId: String): AiAgentEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAgent(agent: AiAgentEntity)

    @Query("UPDATE ai_agents SET isAutoFillAssigned = 0")
    suspend fun clearAutoFillAssignment()

    @Query("UPDATE ai_agents SET isAutoFillAssigned = 1, isActive = 1 WHERE agentId = :agentId")
    suspend fun markAutoFillAssigned(agentId: String)

    @Transaction
    suspend fun assignAutoFillAgentExclusive(agentId: String) {
        clearAutoFillAssignment()
        markAutoFillAssigned(agentId)
    }

    @Transaction
    suspend fun upsertAutoFillAgentExclusive(agent: AiAgentEntity) {
        clearAutoFillAssignment()
        upsertAgent(agent)
    }

    @Query("DELETE FROM ai_agents WHERE agentId = :agentId")
    suspend fun deleteAgentById(agentId: String)
}
