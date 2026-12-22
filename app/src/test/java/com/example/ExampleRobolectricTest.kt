package com.example

import android.content.Context
import android.util.Base64
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.ClonedAppEntity
import com.example.data.local.ContainerProfileEntity
import com.example.data.local.PrismVaultDatabase
import com.example.data.local.VaultSecurityPrefs
import com.example.data.local.VirtualSpaceEntity
import com.example.data.partition.ContainerPartitionManager
import com.example.data.partition.InstalledAppScanner
import com.example.data.remote.VpnGateApiClient
import com.example.isolation.IsolatedProcessBridge
import com.example.model.ProfileCategoryPresets
import com.example.model.SocialBlueprintCatalog
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun `read string from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("PrismVault", appName)
    }

    @Test
    fun `social catalog identifies device social packages and infers urls`() {
        assertTrue(SocialBlueprintCatalog.isLikelySocialApp("com.facebook.katana", "Facebook"))
        assertTrue(SocialBlueprintCatalog.isLikelySocialApp("com.zing.zalo", "Zalo"))
        assertTrue(SocialBlueprintCatalog.isLikelySocialApp("com.zhiliaoapp.musically", "TikTok"))
        assertFalse(SocialBlueprintCatalog.isLikelySocialApp("com.sec.android.app.camera", "Camera"))

        assertEquals(
            "https://chat.zalo.me",
            SocialBlueprintCatalog.inferWebUrl("com.zing.zalo", "Zalo")
        )
        assertEquals(
            "https://www.threads.com",
            SocialBlueprintCatalog.inferWebUrl("com.custom.threadsclone", "Threads")
        )
    }

    @Test
    fun `isolated process bridge and package scanner produce valid container metadata`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val scanner = InstalledAppScanner(context)
        val apps = scanner.scanInstalledLauncherApps()
        // PackageManager query executes cleanly without crashing on Robolectric context
        assertTrue(apps.none { it.packageName == context.packageName })

        val bridge = IsolatedProcessBridge(context)
        val receipt = bridge.provisionInIsolatedProcess(
            packageName = "com.facebook.katana",
            appId = "app_fb_01",
            profileId = "prof_01",
            signingDigest = "AABBCC112233"
        )
        assertTrue(receipt.slotIndex in 0 until IsolatedProcessBridge.SLOT_COUNT)
        assertTrue(receipt.isolatedToken.isNotBlank())
        assertTrue(receipt.processLabel.startsWith(":prism_clone_"))
    }

    @Test
    fun `second space dao switches spaces atomically and binds per-space vpngate node`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, PrismVaultDatabase::class.java)
            .allowMainThreadQueries()
            .build()

        try {
            val spaceDao = db.virtualSpaceDao()
            val appDao = db.clonedAppDao()

            spaceDao.insertSpace(
                VirtualSpaceEntity(
                    spaceId = "space_2",
                    spaceName = "Không gian thứ 2",
                    processSlotIndex = 0,
                    isActive = true
                )
            )
            spaceDao.insertSpace(
                VirtualSpaceEntity(
                    spaceId = "space_3",
                    spaceName = "Không gian Ẩn danh",
                    processSlotIndex = 1,
                    pinHash = "hash1234",
                    isActive = false
                )
            )

            spaceDao.bindVpnToSpace(
                spaceId = "space_3",
                ip = "203.0.113.55",
                country = "Japan",
                countryShort = "JP",
                host = "vpn-jp-99",
                port = 443,
                proto = "TCP"
            )
            spaceDao.switchActiveSpaceAtomically("space_3")

            val s2 = spaceDao.getSpaceById("space_2")!!
            val s3 = spaceDao.getSpaceById("space_3")!!
            assertFalse(s2.isActive)
            assertTrue(s3.isActive)
            assertEquals("203.0.113.55", s3.boundVpnIp)
            assertEquals("JP", s3.boundVpnCountryShort)

            appDao.insertApp(
                ClonedAppEntity(
                    appId = "app_zalo",
                    spaceId = "space_3",
                    blueprintKey = "com.zing.zalo",
                    displayName = "Zalo",
                    packageName = "com.zing.zalo",
                    launchUrl = "https://chat.zalo.me",
                    accentHex = 0xFF0068FF,
                    partitionRootPath = "/tmp/app_zalo",
                    isolatedSlotIndex = 1
                )
            )
            val space2Apps = appDao.observeAppsForSpace("space_2").first()
            val space3Apps = appDao.observeAppsForSpace("space_3").first()
            assertTrue(space2Apps.isEmpty())
            assertEquals(1, space3Apps.size)
            assertEquals("Zalo", space3Apps.first().app.displayName)
        } finally {
            db.close()
        }
    }

    @Test
    fun `vpngate csv parser decodes opvn metadata`() {
        val ovpnSample = """
            client
            dev tun
            proto tcp
            remote 203.0.113.10 443
            cipher AES-256-CBC
        """.trimIndent()
        val encoded = Base64.encodeToString(ovpnSample.toByteArray(), Base64.NO_WRAP)
        val csv = """
            *vpn_servers
            #HostName,IP,Score,Ping,Speed,CountryLong,CountryShort,NumVpnSessions,Uptime,TotalUsers,TotalTraffic,LogType,Operator,Message,OpenVPN_ConfigData_Base64
            vpn-jp-01,203.0.113.10,950000,28,150000000,Japan,JP,42,86400,1200,999999,2wk,"University of Tsukuba",,${encoded}
            *
        """.trimIndent()

        val client = VpnGateApiClient()
        val parsed = client.parseVpnGateCsv(csv)
        assertEquals(1, parsed.size)
        val server = parsed.first()
        assertEquals("203.0.113.10", server.ip)
        assertEquals("JP", server.countryShort)
        assertEquals(443, server.ovpnPort)
        assertEquals("TCP", server.ovpnProto)
        assertEquals("AES-256-CBC", server.ovpnCipher)
        assertEquals(150.0, server.speedMbps, 0.01)
    }

    @Test
    fun `atomic profile switch isolates active state and preserves v3 isolated app metadata in Room`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, PrismVaultDatabase::class.java)
            .allowMainThreadQueries()
            .build()

        try {
            val appDao = db.clonedAppDao()
            val profileDao = db.containerProfileDao()

            val app = ClonedAppEntity(
                appId = "app_1",
                blueprintKey = "com.zhiliaoapp.musically",
                displayName = "TikTok",
                packageName = "com.zhiliaoapp.musically",
                launchUrl = "https://www.tiktok.com",
                versionName = "37.2.4",
                apkSizeBytes = 148_500_000L,
                iconPath = "/tmp/app_1/app_icon.png",
                accentHex = 0xFFFF0050,
                partitionRootPath = "/tmp/app_1",
                isolatedSlotIndex = 2,
                isolatedProcessPid = 19402,
                isOsIsolatedVerified = true,
                signingDigestShort = "DEADBEEF1234",
                isolatedToken = "a1b2c3d4",
                activeProfileId = "p1"
            )
            appDao.insertApp(app)

            val p1 = ContainerProfileEntity(
                profileId = "p1",
                appId = "app_1",
                profileName = "Chính chủ",
                aliasHandle = "@main",
                partitionSuffix = "vault_p1",
                avatarColorHex = 0xFF00E5FF,
                userAgentPreset = "S24_ULTRA_MOBILE",
                isActive = true
            )
            val p2 = ContainerProfileEntity(
                profileId = "p2",
                appId = "app_1",
                profileName = "Ẩn danh",
                aliasHandle = "@stealth",
                partitionSuffix = "vault_p2",
                avatarColorHex = 0xFF10B981,
                userAgentPreset = "STEALTH_ANDROID_PIXEL",
                isActive = false
            )
            profileDao.insertProfile(p1)
            profileDao.insertProfile(p2)

            profileDao.switchProfileAtomically(appDao, "app_1", "p2")

            val updatedP1 = profileDao.getProfileById("p1")!!
            val updatedP2 = profileDao.getProfileById("p2")!!
            val updatedApp = appDao.getAppById("app_1")!!

            assertFalse(updatedP1.isActive)
            assertTrue(updatedP2.isActive)
            assertEquals("p2", updatedApp.activeProfileId)
            assertEquals("37.2.4", updatedApp.versionName)
            assertEquals(148_500_000L, updatedApp.apkSizeBytes)
            assertEquals("/tmp/app_1/app_icon.png", updatedApp.iconPath)
            assertEquals(2, updatedApp.isolatedSlotIndex)
            assertEquals(19402, updatedApp.isolatedProcessPid)
            assertTrue(updatedApp.isOsIsolatedVerified)
            assertEquals("a1b2c3d4", updatedApp.isolatedToken)
        } finally {
            db.close()
        }
    }

    @Test
    fun `master pin stealth prefs and storage optimizer preserve login sessions`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = VaultSecurityPrefs(context)
        prefs.setMasterPin("2580")
        assertTrue(prefs.hasMasterPin())
        assertTrue(prefs.verifyMasterPin("2580"))
        assertFalse(prefs.verifyMasterPin("1234"))
        prefs.setMasterPin(null)
        assertFalse(prefs.hasMasterPin())

        prefs.setStealthDisguiseEnabled(true)
        assertTrue(prefs.isStealthDisguiseEnabled())
        prefs.setStealthDisguiseEnabled(false)
        assertFalse(prefs.isStealthDisguiseEnabled())

        assertTrue(SocialBlueprintCatalog.presets.any { it.key == "youtube" })
        assertTrue(ProfileCategoryPresets.labels.contains("Bán hàng"))

        val partitionMgr = ContainerPartitionManager(context)
        partitionMgr.initializeProfilePartition("app_yt", "prof_vip", "VIP", "https://m.youtube.com")
        val profDir = partitionMgr.getProfileDir("app_yt", "prof_vip")
        val cookiesFile = java.io.File(profDir, "cookies_vault.json")
        cookiesFile.writeText("[{\"url\":\"https://m.youtube.com\",\"cookie\":\"SID=keep_me_logged_in\"}]")
        val cacheJunk = java.io.File(java.io.File(profDir, "cache_sandbox"), "heavy_blob.bin")
        cacheJunk.writeBytes(ByteArray(4096) { 1 })

        val freed = partitionMgr.clearProfileCachePreservingSessions("app_yt", "prof_vip")
        assertTrue(freed >= 4096L)
        assertTrue(cookiesFile.exists())
        assertTrue(cookiesFile.readText().contains("keep_me_logged_in"))
    }

    @Test
    fun `openvpn parser and per-container vpn intent isolate tunnels by containerId`() {
        val rawOvpn = """
            client
            dev tun
            proto udp
            remote vpn.example.net 1195
            resolv-retry infinite
            cipher AES-256-GCM
            auth SHA256
            tun-mtu 1420
            dhcp-option DNS 1.1.1.1
            dhcp-option DNS 9.9.9.9
            route 10.8.0.0 255.255.255.0
            <ca>
            -----BEGIN CERTIFICATE-----
            MOCKCERTDATA
            -----END CERTIFICATE-----
            </ca>
        """.trimIndent()

        val client = VpnGateApiClient()
        val parsed = client.parseOpenVpnConfig(rawOvpn)
        assertTrue(parsed.hasValidTransport)
        assertTrue(parsed.hasEmbeddedCredentials)
        assertEquals("vpn.example.net", parsed.remoteHost)
        assertEquals(1195, parsed.remotePort)
        assertEquals("UDP", parsed.proto)
        assertEquals("AES-256-GCM", parsed.cipher)
        assertEquals("SHA256", parsed.authDigest)
        assertEquals(1420, parsed.tunMtu)
        assertEquals(listOf("1.1.1.1", "9.9.9.9"), parsed.dhcpDnsServers)

        val context = ApplicationProvider.getApplicationContext<Context>()
        val fbIntent = com.example.vpn.PrismVpnService.buildConnectIntent(
            context = context,
            containerId = "app_fb:prof_sales",
            profileId = "prof_sales",
            ip = "203.0.113.10",
            port = parsed.remotePort,
            proto = parsed.proto,
            country = "Japan",
            containerName = "Facebook",
            profileName = "Bán hàng",
            parsedConfig = parsed,
            allowedPackage = "com.facebook.katana"
        )
        assertEquals("app_fb:prof_sales", fbIntent.getStringExtra(com.example.vpn.PrismVpnService.EXTRA_CONTAINER_ID))
        assertEquals(1420, fbIntent.getIntExtra(com.example.vpn.PrismVpnService.EXTRA_MTU, 1500))
        assertEquals("AES-256-GCM", fbIntent.getStringExtra(com.example.vpn.PrismVpnService.EXTRA_CIPHER))
        assertTrue(fbIntent.getBooleanExtra(com.example.vpn.PrismVpnService.EXTRA_HAS_OVPN_CREDS, false))
    }

    @Test
    fun `work profile manager separates OS data paths and container cache paths per clone`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val wpManager = com.example.workprofile.WorkProfileManager(context)
        val provisionIntent = wpManager.buildProvisionManagedProfileIntent()
        assertEquals(
            android.app.admin.DevicePolicyManager.ACTION_PROVISION_MANAGED_PROFILE,
            provisionIntent.action
        )

        val status = wpManager.inspectWorkProfileStatus()
        assertTrue(status.osProfiles.isNotEmpty())

        val clone1Layout = wpManager.describeCloneStorageLayout(
            packageName = "com.facebook.katana",
            appId = "app_fb1",
            profileId = "prof_personal",
            processSlotIndex = 0,
            osUserId = 10
        )
        val clone2Layout = wpManager.describeCloneStorageLayout(
            packageName = "com.facebook.katana",
            appId = "app_fb1",
            profileId = "prof_work",
            processSlotIndex = 1,
            osUserId = 11
        )
        assertFalse(clone1Layout.osDataDirectory == clone2Layout.osDataDirectory)
        assertFalse(clone1Layout.osCacheDirectory == clone2Layout.osCacheDirectory)
        assertFalse(clone1Layout.containerPartitionDir == clone2Layout.containerPartitionDir)
        assertFalse(clone1Layout.containerCacheDir == clone2Layout.containerCacheDir)
        assertFalse(clone1Layout.webViewDataDirSuffix == clone2Layout.webViewDataDirSuffix)
    }

    @Test
    fun `1 to 1 fixed ip allocation assigns unique unassigned vpn ips per space`() = runTest {
        val samplePool = listOf(
            com.example.data.local.VpnServerEntity(
                ip = "198.51.100.1",
                hostName = "vpn-jp-1",
                score = 900000L,
                pingMs = 18,
                speedMbps = 120.0,
                countryLong = "Japan",
                countryShort = "JP",
                numSessions = 12,
                uptimeSeconds = 36000L,
                totalUsers = 500L,
                logType = "2wk",
                operatorName = "Academic",
                message = "",
                ovpnPort = 443,
                ovpnProto = "TCP",
                ovpnCipher = "AES-256-CBC",
                ovpnConfigDecoded = ""
            ),
            com.example.data.local.VpnServerEntity(
                ip = "198.51.100.2",
                hostName = "vpn-jp-2",
                score = 880000L,
                pingMs = 24,
                speedMbps = 110.0,
                countryLong = "Japan",
                countryShort = "JP",
                numSessions = 10,
                uptimeSeconds = 20000L,
                totalUsers = 400L,
                logType = "2wk",
                operatorName = "Academic",
                message = "",
                ovpnPort = 1194,
                ovpnProto = "UDP",
                ovpnCipher = "AES-256-GCM",
                ovpnConfigDecoded = ""
            ),
            com.example.data.local.VpnServerEntity(
                ip = "198.51.100.3",
                hostName = "vpn-sg-1",
                score = 870000L,
                pingMs = 30,
                speedMbps = 95.0,
                countryLong = "Singapore",
                countryShort = "SG",
                numSessions = 8,
                uptimeSeconds = 18000L,
                totalUsers = 300L,
                logType = "2wk",
                operatorName = "Academic",
                message = "",
                ovpnPort = 443,
                ovpnProto = "TCP",
                ovpnCipher = "AES-256-CBC",
                ovpnConfigDecoded = ""
            )
        )

        val space1Pick = com.example.ui.viewmodel.VaultViewModel.pickUnassignedVpnServer(
            pool = samplePool,
            occupiedIps = emptySet(),
            preferredCountryCode = "JP"
        )!!
        assertEquals("198.51.100.1", space1Pick.ip)

        val space2Pick = com.example.ui.viewmodel.VaultViewModel.pickUnassignedVpnServer(
            pool = samplePool,
            occupiedIps = setOf(space1Pick.ip),
            preferredCountryCode = "JP"
        )!!
        assertEquals("198.51.100.2", space2Pick.ip)

        val space3Pick = com.example.ui.viewmodel.VaultViewModel.pickUnassignedVpnServer(
            pool = samplePool,
            occupiedIps = setOf(space1Pick.ip, space2Pick.ip),
            preferredCountryCode = "JP"
        )!!
        // Falls back to remaining unassigned IP so no two Spaces ever share an IP
        assertEquals("198.51.100.3", space3Pick.ip)

        val exhausted = com.example.ui.viewmodel.VaultViewModel.pickUnassignedVpnServer(
            pool = samplePool,
            occupiedIps = setOf("198.51.100.1", "198.51.100.2", "198.51.100.3")
        )
        assertEquals(null, exhausted)

        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, PrismVaultDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val spaceDao = db.virtualSpaceDao()
            spaceDao.insertSpace(
                VirtualSpaceEntity(
                    spaceId = "space_fixed_1",
                    spaceName = "Space 1",
                    boundVpnIp = space1Pick.ip
                )
            )
            spaceDao.updateSpaceDeviceAndShield(
                spaceId = "space_fixed_1",
                devicePreset = com.example.model.UserAgentPreset.GALAXY_S26_ULTRA.name,
                blockThirdPartyCookies = true,
                blockWebRtcLeak = true,
                dnsShieldEnabled = true,
                fingerprintShieldEnabled = true
            )
            val saved = spaceDao.getSpaceById("space_fixed_1")!!
            assertEquals("GALAXY_S26_ULTRA", saved.preferredDevicePreset)
            assertTrue(saved.dnsShieldEnabled)
            assertTrue(saved.fingerprintShieldEnabled)
        } finally {
            db.close()
        }
    }

    @Test
    fun `smart latest android device presets and shield injection engine generate coherent scripts`() {
        val flagships = com.example.model.UserAgentPreset.latestAndroidFlagships
        assertTrue(flagships.size >= 12)
        assertTrue(flagships.any { it == com.example.model.UserAgentPreset.GALAXY_S26_ULTRA })
        assertTrue(flagships.any { it == com.example.model.UserAgentPreset.PIXEL_10_PRO_XL })
        assertTrue(flagships.any { it == com.example.model.UserAgentPreset.XIAOMI_15_ULTRA })
        assertTrue(flagships.any { it == com.example.model.UserAgentPreset.OPPO_FIND_X8_PRO })
        assertTrue(flagships.any { it == com.example.model.UserAgentPreset.VIVO_X200_PRO })
        assertTrue(flagships.any { it == com.example.model.UserAgentPreset.ONEPLUS_13 })
        assertTrue(flagships.any { it == com.example.model.UserAgentPreset.ROG_PHONE_9_PRO })
        assertTrue(flagships.any { it == com.example.model.UserAgentPreset.SONY_XPERIA_1_VI })

        val nextDevice = com.example.model.UserAgentPreset.smartNextAndroidFlagship(
            currentName = com.example.model.UserAgentPreset.GALAXY_S26_ULTRA.name,
            seedKey = "space_test"
        )
        assertFalse(nextDevice == com.example.model.UserAgentPreset.GALAXY_S26_ULTRA)

        val script = com.example.isolation.ShieldInjectionEngine.buildShieldSpoofScript(
            preset = com.example.model.UserAgentPreset.GALAXY_S26_ULTRA,
            blockWebRtcLeak = true,
            dnsShieldEnabled = true,
            fingerprintShieldEnabled = true,
            containerSalt = "app_1_prof_1"
        )
        assertTrue(script.contains("SM-S948B"))
        assertTrue(script.contains("Adreno (TM) 840"))
        assertTrue(script.contains("RTCPeerConnection"))
        assertTrue(script.contains("doNotTrack"))
        assertTrue(script.contains("userAgentData"))
    }

    @Test
    fun `url sanitizer intent fallback extractor and atomic profile insert prevent blank screens`() = runTest {
        assertEquals(
            com.example.isolation.ShieldInjectionEngine.DEFAULT_FALLBACK_URL,
            com.example.isolation.ShieldInjectionEngine.sanitizeLaunchUrl("   ")
        )
        assertEquals(
            "https://m.facebook.com",
            com.example.isolation.ShieldInjectionEngine.sanitizeLaunchUrl("m.facebook.com")
        )
        assertEquals(
            "https://m.facebook.com/login/?next=1",
            com.example.isolation.ShieldInjectionEngine.extractBrowserFallbackUrl(
                "intent://profile/#Intent;scheme=fb;package=com.facebook.katana;S.browser_fallback_url=https%3A%2F%2Fm.facebook.com%2Flogin%2F%3Fnext%3D1;end"
            )
        )
        assertEquals(
            null,
            com.example.isolation.ShieldInjectionEngine.extractBrowserFallbackUrl("fb://profile")
        )

        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, PrismVaultDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val appDao = db.clonedAppDao()
            val profileDao = db.containerProfileDao()
            val app = ClonedAppEntity(
                appId = "app_atomic",
                blueprintKey = "zalo",
                displayName = "Zalo",
                packageName = "com.zing.zalo",
                launchUrl = "https://chat.zalo.me",
                accentHex = 0xFF0068FF,
                partitionRootPath = "/tmp/app_atomic",
                activeProfileId = "prof_atomic"
            )
            val profile = ContainerProfileEntity(
                profileId = "prof_atomic",
                appId = "app_atomic",
                profileName = "Chính",
                aliasHandle = "@zalo",
                partitionSuffix = "vault_zalo",
                avatarColorHex = 0xFF0068FF,
                userAgentPreset = "GALAXY_S26_ULTRA",
                isActive = true
            )
            appDao.insertAppWithProfile(profileDao, app, profile)

            val loaded = appDao.observeAppsWithProfiles().first().first { it.app.appId == "app_atomic" }
            assertEquals(1, loaded.profiles.size)
            assertEquals("prof_atomic", loaded.profiles.first().profileId)
        } finally {
            db.close()
        }
    }

    @Test
    fun `ai agent directive json parser builds multi space plans and apps with tasks`() {
        val sampleJson = """
            {
              "directiveSummary": "Thiết lập 2 không gian bán hàng đa kênh",
              "spaces": [
                {
                  "spaceName": "TikTok Shop JP",
                  "subtitle": "Livestream & Seed Nhật",
                  "preferredCountryCode": "JP",
                  "devicePreset": "GALAXY_S26_ULTRA",
                  "accentColorName": "PINK",
                  "blockThirdPartyCookies": true,
                  "blockWebRtcLeak": true,
                  "dnsShieldEnabled": true,
                  "fingerprintShieldEnabled": true,
                  "appsToClone": [
                    {
                      "appName": "TikTok",
                      "packageName": "com.zhiliaoapp.musically",
                      "launchUrl": "https://www.tiktok.com",
                      "profileName": "Shop 01",
                      "categoryLabel": "Bán hàng",
                      "useDesktopMode": false
                    }
                  ],
                  "tasks": [
                    {
                      "title": "Bật 4 lớp Shield",
                      "description": "Chống rò rỉ WebRTC & Fingerprint",
                      "taskType": "CONFIGURE_SHIELD",
                      "targetAppName": null,
                      "targetPackageName": null,
                      "targetLaunchUrl": null,
                      "priority": 1
                    },
                    {
                      "title": "Mở TikTok Live cô lập",
                      "description": "Chạy trong :prism_clone_N",
                      "taskType": "LAUNCH_ISOLATED",
                      "targetAppName": "TikTok",
                      "targetPackageName": "com.zhiliaoapp.musically",
                      "targetLaunchUrl": "https://www.tiktok.com",
                      "priority": 2
                    }
                  ]
                },
                {
                  "spaceName": "Zalo CSKH SG",
                  "subtitle": "Chăm sóc khách hàng",
                  "preferredCountryCode": "SG",
                  "devicePreset": "PIXEL_10_PRO_XL",
                  "accentColorName": "CYAN",
                  "blockThirdPartyCookies": true,
                  "blockWebRtcLeak": true,
                  "dnsShieldEnabled": true,
                  "fingerprintShieldEnabled": true,
                  "appsToClone": [
                    {
                      "appName": "Zalo",
                      "packageName": "",
                      "launchUrl": "",
                      "profileName": "CSKH 01",
                      "categoryLabel": "Công việc",
                      "useDesktopMode": true
                    }
                  ],
                  "tasks": [
                    {
                      "title": "Kết nối VPN Singapore",
                      "description": "Gán IP cố định SG",
                      "taskType": "BIND_CONNECT_VPN",
                      "priority": 1
                    }
                  ]
                }
              ]
            }
        """.trimIndent()

        val plan = com.example.data.ai.GeminiSecurityRepository.parseAgentDirectivePlanJson(sampleJson)
        assertEquals("Thiết lập 2 không gian bán hàng đa kênh", plan.directiveSummary)
        assertEquals(2, plan.spaces.size)

        val space1 = plan.spaces[0]
        assertEquals("TikTok Shop JP", space1.spaceName)
        assertEquals("JP", space1.preferredCountryCode)
        assertEquals("GALAXY_S26_ULTRA", space1.devicePreset)
        assertEquals(1, space1.appsToClone.size)
        assertEquals(2, space1.tasks.size)
        assertEquals("CONFIGURE_SHIELD", space1.tasks[0].taskType)

        val space2 = plan.spaces[1]
        assertEquals("Zalo CSKH SG", space2.spaceName)
        assertEquals("com.zing.zalo", space2.appsToClone[0].packageName)
        assertEquals("https://chat.zalo.me", space2.appsToClone[0].launchUrl)
        assertTrue(space2.appsToClone[0].useDesktopMode)
        assertEquals("BIND_CONNECT_VPN", space2.tasks[0].taskType)
    }

    @Test
    fun `space task dao inserts updates status and cascades on space delete`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, PrismVaultDatabase::class.java)
            .allowMainThreadQueries()
            .build()

        try {
            val spaceDao = db.virtualSpaceDao()
            val taskDao = db.spaceTaskDao()

            spaceDao.insertSpace(
                VirtualSpaceEntity(
                    spaceId = "space_agent_1",
                    spaceName = "Không gian AI 1",
                    processSlotIndex = 0,
                    isActive = true
                )
            )

            taskDao.insertAll(
                listOf(
                    com.example.data.local.SpaceTaskEntity(
                        taskId = "t1",
                        spaceId = "space_agent_1",
                        title = "Bật Shield",
                        taskType = "CONFIGURE_SHIELD",
                        priority = 1
                    ),
                    com.example.data.local.SpaceTaskEntity(
                        taskId = "t2",
                        spaceId = "space_agent_1",
                        title = "Xoay thiết bị",
                        taskType = "ROTATE_DEVICE",
                        priority = 2
                    )
                )
            )

            val initial = taskDao.observeTasksForSpace("space_agent_1").first()
            assertEquals(2, initial.size)
            assertEquals("PENDING", initial[0].status)

            taskDao.updateTaskStatus(
                taskId = "t1",
                status = "DONE",
                summary = "Đã bật 4 lớp Shield",
                completedAt = 123456L
            )
            val updated = taskDao.getTasksForSpaceOnce("space_agent_1")
            val t1 = updated.first { it.taskId == "t1" }
            assertEquals("DONE", t1.status)
            assertEquals("Đã bật 4 lớp Shield", t1.lastRunSummary)

            spaceDao.deleteSpaceById("space_agent_1")
            val afterDelete = taskDao.getTasksForSpaceOnce("space_agent_1")
            assertTrue(afterDelete.isEmpty())
        } finally {
            db.close()
        }
    }

    @Test
    fun `facebook account codec parses exports computes totp and reads config specs`() {
        val rawImport = """
            # Comment line should be skipped
            1000123456789|pass123!|fb1@mail.com|GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ|c_user=1000123456789; xs=abc%3Adef; fr=xyz|space=FB Shop; device=GALAXY_S26_ULTRA; vpn=SG(1.2.3.4); shield=4/4
            |passNoUid|fb2@mail.com||c_user=9988776655; xs=token2|desktop=true
            invalid line without separator
        """.trimIndent()

        val parsed = com.example.data.accounts.FacebookAccountCodec.parseImportBlock(rawImport)
        assertEquals(2, parsed.accounts.size)
        assertEquals(1, parsed.skippedLines)

        val first = parsed.accounts[0]
        assertEquals("1000123456789", first.uid)
        assertEquals("pass123!", first.password)
        assertEquals("fb1@mail.com", first.email)
        assertEquals("GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ", first.twoFactorSecret)
        assertTrue(first.cookieString.contains("xs=abc%3Adef"))

        val second = parsed.accounts[1]
        assertEquals("9988776655", second.uid)

        val hint1 = com.example.data.accounts.FacebookAccountCodec.parseConfigSpec(first.configSpec)
        assertEquals("FB Shop", hint1.spaceName)
        assertEquals(com.example.model.UserAgentPreset.GALAXY_S26_ULTRA, hint1.devicePreset)
        assertEquals("SG", hint1.countryCode)
        assertTrue(hint1.shieldEnabled)

        val hint2 = com.example.data.accounts.FacebookAccountCodec.parseConfigSpec(second.configSpec)
        assertTrue(hint2.useDesktopMode)
        assertEquals(com.example.model.UserAgentPreset.DESKTOP_LINUX_ISOLATED, hint2.devicePreset)

        // RFC 6238 SHA-1 test vector at T=59s (20-byte ASCII "12345678901234567890" -> 94287082 -> 6 digits 287082)
        val totp = com.example.data.accounts.FacebookAccountCodec.computeTotpCode(
            base32Secret = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ",
            timeMillis = 59_000L
        )
        assertEquals("287082", totp)

        val exported = com.example.data.accounts.FacebookAccountCodec.formatExportLine(
            uid = "1000123456789",
            password = "pa|ss\n1",
            email = "fb1@mail.com",
            twoFactorSecret = "JBSWY3DPEHPK3PXP",
            cookieString = "c_user=1000123456789; xs=1|2",
            configSpec = "space=Shop A; device=GALAXY_S26_ULTRA"
        )
        assertEquals(
            "1000123456789|pa/ss 1|fb1@mail.com|JBSWY3DPEHPK3PXP|c_user=1000123456789; xs=1/2|space=Shop A; device=GALAXY_S26_ULTRA",
            exported
        )
    }

    @Test
    fun `facebook account dao persists accounts and syncs cookie partition files`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, PrismVaultDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val partitionManager = ContainerPartitionManager(context)

        try {
            val spaceDao = db.virtualSpaceDao()
            val accountDao = db.facebookAccountDao()

            spaceDao.insertSpace(
                VirtualSpaceEntity(
                    spaceId = "space_fb_1",
                    spaceName = "FB Bán hàng",
                    processSlotIndex = 1,
                    isActive = true
                )
            )

            val account = com.example.data.local.FacebookAccountEntity(
                accountId = "fb_acc_1",
                spaceId = "space_fb_1",
                appId = "app_fb_1",
                profileId = "prof_fb_1",
                uid = "1000555666777",
                password = "secret",
                email = "shop@fb.vn",
                twoFactorSecret = "JBSWY3DPEHPK3PXP",
                cookieString = "c_user=1000555666777; xs=tok123",
                configSpec = "space=FB Bán hàng; device=GALAXY_S26_ULTRA",
                displayName = "FB Shop 01",
                status = "ACTIVE"
            )
            accountDao.insertAccount(account)

            val loaded = accountDao.getAccountByProfileId("prof_fb_1")
            assertEquals("1000555666777", loaded?.uid)
            assertEquals("shop@fb.vn", loaded?.email)

            partitionManager.initializeProfilePartition(
                appId = "app_fb_1",
                profileId = "prof_fb_1",
                profileName = "FB Shop 01",
                launchUrl = "https://m.facebook.com"
            )
            partitionManager.writeRawCookiesToPartition(
                appId = "app_fb_1",
                profileId = "prof_fb_1",
                targetUrl = "https://m.facebook.com",
                rawCookieString = account.cookieString
            )
            val readBackCookie = partitionManager.readProfileCookiesRaw("app_fb_1", "prof_fb_1")
            assertEquals("c_user=1000555666777; xs=tok123", readBackCookie)

            accountDao.deleteAccountById("fb_acc_1")
            assertTrue(accountDao.getAllAccountsOnce().isEmpty())
            partitionManager.deleteProfilePartition("app_fb_1", "prof_fb_1")
        } finally {
            db.close()
        }
    }

    @Test
    fun `geo locale sync engine aligns timezone language coordinates with vpn and detects mismatch`() {
        val syncedReport = com.example.isolation.GeoLocaleSyncEngine.evaluateConsistency(
            geoLocaleSyncEnabled = true,
            configuredCountryCode = "AUTO",
            vpnIp = "219.100.37.15",
            vpnCountryShort = "JP",
            vpnCountryLong = "Japan",
            containerSalt = "space_jp_1"
        )
        assertEquals(
            com.example.isolation.GeoConsistencyStatus.SYNCED_WITH_VPN,
            syncedReport.status
        )
        assertEquals("JP", syncedReport.profile.countryCode)
        assertEquals("Asia/Tokyo", syncedReport.profile.timezoneId)
        assertEquals(540, syncedReport.profile.utcOffsetMinutes)
        assertEquals("ja-JP", syncedReport.profile.primaryLanguage)
        assertTrue(syncedReport.profile.acceptLanguageHeader.startsWith("ja-JP"))
        assertTrue(syncedReport.profile.latitude in 35.0..36.5)
        assertTrue(syncedReport.profile.longitude in 139.0..140.5)

        val mismatchReport = com.example.isolation.GeoLocaleSyncEngine.evaluateConsistency(
            geoLocaleSyncEnabled = true,
            configuredCountryCode = "US",
            vpnIp = "219.100.37.15",
            vpnCountryShort = "JP",
            vpnCountryLong = "Japan",
            containerSalt = "space_jp_1"
        )
        assertEquals(
            com.example.isolation.GeoConsistencyStatus.COUNTRY_MISMATCH,
            mismatchReport.status
        )

        val disabledReport = com.example.isolation.GeoLocaleSyncEngine.evaluateConsistency(
            geoLocaleSyncEnabled = false,
            configuredCountryCode = "AUTO",
            vpnIp = "219.100.37.15",
            vpnCountryShort = "JP",
            vpnCountryLong = "Japan",
            containerSalt = "space_jp_1"
        )
        assertEquals(
            com.example.isolation.GeoConsistencyStatus.SYNC_DISABLED,
            disabledReport.status
        )

        val headers = com.example.isolation.ShieldInjectionEngine.buildAcceptLanguageHeaders(syncedReport.profile)
        assertEquals(syncedReport.profile.acceptLanguageHeader, headers["Accept-Language"])

        val spoofScript = com.example.isolation.ShieldInjectionEngine.buildShieldSpoofScript(
            preset = com.example.model.UserAgentPreset.GALAXY_S25_ULTRA,
            blockWebRtcLeak = true,
            dnsShieldEnabled = true,
            fingerprintShieldEnabled = true,
            containerSalt = "space_jp_1",
            geoProfile = syncedReport.profile
        )
        assertTrue(spoofScript.contains("Asia/Tokyo"))
        assertTrue(spoofScript.contains("ja-JP"))
        assertTrue(spoofScript.contains("var __pvJsOffset = -540;"))
        assertTrue(spoofScript.contains("navigator, 'geolocation'"))
        assertTrue(spoofScript.contains(syncedReport.profile.latitude.toString()))
    }

    @Test
    fun `isolated temp mail otp extraction and persona automation script work correctly`() {
        assertEquals(
            "48291",
            com.example.isolation.IsolatedTempMailClient.extractOtpFromText("FB-48291 is your Facebook confirmation code")
        )
        assertEquals(
            "739204",
            com.example.isolation.IsolatedTempMailClient.extractOtpFromText("Your verification code in 2026 is 739204.")
        )
        assertEquals(1, com.example.isolation.TempMailProvider.entries.size)
        assertEquals(
            "https://www.vookmail.com/",
            com.example.isolation.TempMailProvider.VOOKMAIL.baseUrl
        )
        val mailbox = com.example.isolation.IsolatedTempMailClient.createMailbox(
            preferredLocalPart = "Pham Duc Anh",
            provider = com.example.isolation.TempMailProvider.VOOKMAIL
        )
        assertTrue(mailbox.address.endsWith("@vookmail.com"))
        assertEquals("https://www.vookmail.com/", mailbox.inboxUrl)
        assertEquals(
            com.example.isolation.TempMailProvider.VOOKMAIL,
            com.example.isolation.IsolatedTempMailClient.pickRandomProvider(
                previousProvider = com.example.isolation.TempMailProvider.VOOKMAIL
            )
        )

        val persona = com.example.isolation.IsolatedAiPersonaEngine.generateLocalFallbackPersona(
            emailOverride = "travel_diary_7457@vookmail.com"
        )
        assertEquals("travel_diary_7457@vookmail.com", persona.email)
        assertTrue(persona.twoFactorSecret.length == 16)

        val autoJs = com.example.isolation.IsolatedAiPersonaEngine.buildAutoStepJs(persona)
        assertTrue(autoJs.contains("locale=en_US"))
        assertTrue(autoJs.contains("Create new account"))
        assertTrue(autoJs.contains("travel_diary_7457@vookmail.com"))

        val otpJs = com.example.isolation.IsolatedAiPersonaEngine.buildFillOtpJs("48291")
        assertTrue(otpJs.contains("48291"))

        assertTrue(autoJs.contains("NEED_VISION_CAPTCHA"))
        assertTrue(autoJs.contains("NEED_SELFIE_UPLOAD"))
        val captchaJs = com.example.isolation.IsolatedAiPersonaEngine.buildFillCaptchaJs("X9K2P", "Continue")
        assertTrue(captchaJs.contains("X9K2P"))
        assertTrue(captchaJs.contains("Continue"))

        val gridJs = com.example.isolation.IsolatedAiPersonaEngine.buildClickImageGridTilesJs(listOf(2, 5, 8))
        assertTrue(gridJs.contains("[2,5,8]"))

        val selfieJs = com.example.isolation.IsolatedAiPersonaEngine.buildTriggerSelfieUploadJs()
        assertTrue(selfieJs.contains("input[type=\"file\"]"))
        assertEquals("https://thispersondoesnotexist.com/", com.example.isolation.IsolatedSelfieFetcher.SOURCE_URL)

        val inspectJs282 = com.example.isolation.IsolatedAiPersonaEngine.buildInspectNextHumanStepJs(
            com.example.isolation.IsolatedAiPersonaEngine.generateLocalFallbackPersona()
        )
        assertTrue(inspectJs282.contains("CHECKPOINT_282_COMPLETED"))
        assertTrue(inspectJs282.contains("NEED_SELFIE_UPLOAD"))

        val uploadClickParsed = com.example.isolation.IsolatedAiAutomationExecutor.parseCheckpoint282ButtonClickResult(
            "\"{\\\"clicked\\\":true,\\\"label\\\":\\\"Upload image\\\"}\""
        )
        assertTrue(uploadClickParsed.clicked)
        assertEquals("Upload image", uploadClickParsed.label)

        val submitDisabledParsed = com.example.isolation.IsolatedAiAutomationExecutor.parseCheckpoint282ButtonClickResult(
            "\"{\\\"clicked\\\":false,\\\"foundDisabled\\\":true,\\\"label\\\":\\\"Submit\\\"}\""
        )
        assertFalse(submitDisabledParsed.clicked)
        assertTrue(submitDisabledParsed.foundDisabled)
        assertEquals("Submit", submitDisabledParsed.label)

        val submitEnabledParsed = com.example.isolation.IsolatedAiAutomationExecutor.parseCheckpoint282ButtonClickResult(
            "\"{\\\"clicked\\\":true,\\\"foundDisabled\\\":false,\\\"label\\\":\\\"Submit\\\"}\""
        )
        assertTrue(submitEnabledParsed.clicked)
        assertFalse(submitEnabledParsed.foundDisabled)
        assertEquals("Submit", submitEnabledParsed.label)

        val htmlPayload = "<html><body><img src=\"/image\" alt=\"face\"></body></html>"
        assertFalse(
            com.example.isolation.IsolatedSelfieFetcher.isLikelyImageBytes(
                htmlPayload.toByteArray(),
                "text/html"
            )
        )
        assertEquals(
            "https://thispersondoesnotexist.com/image",
            com.example.isolation.IsolatedSelfieFetcher.extractImageSrcFromHtml(htmlPayload)
        )
        val fakeJpeg = ByteArray(1024).apply {
            this[0] = 0xFF.toByte()
            this[1] = 0xD8.toByte()
            this[2] = 0xFF.toByte()
        }
        assertTrue(com.example.isolation.IsolatedSelfieFetcher.isLikelyImageBytes(fakeJpeg, "application/octet-stream"))

        val escapedVookJs = "\"{\\\"email\\\":\\\"fresh_user_99@vookmail.com\\\",\\\"text\\\":\\\"Inbox FB-51209\\\"}\""
        val (parsedVookEmail, parsedVookText) = com.example.isolation.IsolatedTempMailClient.parseExtractVookMailResult(escapedVookJs)
        assertEquals("fresh_user_99@vookmail.com", parsedVookEmail)
        assertEquals("51209", com.example.isolation.IsolatedTempMailClient.extractOtpFromText(parsedVookText))

        val rotatingDomainJs = "\"{\\\"email\\\":\\\"alex_9281@ottxt.com\\\",\\\"text\\\":\\\"support@vookmail.com Your temp email alex_9281@ottxt.com\\\"}\""
        val (rotatingEmail, _) = com.example.isolation.IsolatedTempMailClient.parseExtractVookMailResult(rotatingDomainJs)
        assertEquals("alex_9281@ottxt.com", rotatingEmail)
        assertEquals(
            "demo42@mailquix.com",
            com.example.isolation.IsolatedTempMailClient.extractMailboxEmailAddress("Contact support@vookmail.com - Inbox: demo42@mailquix.com")
        )

        val resetVookJs = com.example.isolation.IsolatedTempMailClient.buildResetVookMailSessionJs()
        assertTrue(resetVookJs.contains("localStorage.clear()"))
        assertTrue(resetVookJs.contains("vookmail.com"))
    }

    @Test
    fun `ai agent swarm parses drag drop vision plans builds gesture scripts and detects slider captcha`() {
        assertEquals(5, com.example.isolation.SwarmAgentRole.entries.size)
        assertTrue(com.example.isolation.SwarmAgentRole.GESTURE.shortLabel.isNotBlank())

        val dragJson = """
            {
              "actionType": "drag_drop",
              "targetText": "",
              "inputText": "",
              "tapXNorm": -1,
              "tapYNorm": -1,
              "dragStartXNorm": 0.18,
              "dragStartYNorm": 0.62,
              "dragEndXNorm": 0.78,
              "dragEndYNorm": 0.62,
              "scrollDirection": "down",
              "reasoning": "Kéo thanh trượt sang phải để ghép mảnh CAPTCHA"
            }
        """.trimIndent()
        val dragPlan = com.example.isolation.IsolatedVisionUiNavigator.parseVisionUiActionPlan(dragJson)
        assertEquals("DRAG_DROP", dragPlan.actionType)
        assertEquals(0.18f, dragPlan.dragStartXNorm, 0.001f)
        assertEquals(0.78f, dragPlan.dragEndXNorm, 0.001f)
        assertEquals("DOWN", dragPlan.scrollDirection)

        val tapJson = """
            {
              "actionType": "TAP_COORDINATE",
              "tapXNorm": 0.50,
              "tapYNorm": 0.84,
              "reasoning": "Chạm nút Create new account"
            }
        """.trimIndent()
        val tapPlan = com.example.isolation.IsolatedVisionUiNavigator.parseVisionUiActionPlan(tapJson)
        assertEquals("TAP_COORDINATE", tapPlan.actionType)
        assertEquals(0.50f, tapPlan.tapXNorm, 0.001f)
        assertEquals(0.84f, tapPlan.tapYNorm, 0.001f)

        assertEquals(0.02f, com.example.isolation.IsolatedTouchGestureExecutor.clampNorm(-0.5f), 0.001f)
        assertEquals(0.98f, com.example.isolation.IsolatedTouchGestureExecutor.clampNorm(1.4f), 0.001f)

        val tapJs = com.example.isolation.IsolatedTouchGestureExecutor.buildJsTapAtPointFallback(0.45f, 0.75f)
        assertTrue(tapJs.contains("elementFromPoint"))
        assertTrue(tapJs.contains("PointerEvent"))

        val dragJs = com.example.isolation.IsolatedTouchGestureExecutor.buildJsDragDropFallbackScript(0.2f, 0.6f, 0.8f, 0.6f)
        assertTrue(dragJs.contains("DataTransfer"))
        assertTrue(dragJs.contains("DragEvent"))
        assertTrue(dragJs.contains("range"))

        val domMapJs = com.example.isolation.IsolatedTouchGestureExecutor.buildDomInteractiveMapJs()
        assertTrue(domMapJs.contains("draggable"))
        assertTrue(domMapJs.contains("slider"))

        val sliderDecision = com.example.isolation.CaptchaVisionDecision(
            screenType = "SLIDER_DRAG",
            dragStartXNorm = 0.20f,
            dragStartYNorm = 0.55f,
            dragEndXNorm = 0.74f,
            dragEndYNorm = 0.55f
        )
        assertEquals("SLIDER_DRAG", sliderDecision.screenType)
        assertEquals(0.74f, sliderDecision.dragEndXNorm, 0.001f)

        val persona = com.example.isolation.IsolatedAiPersonaEngine.generateLocalFallbackPersona(
            emailOverride = "swarm_check@vookmail.com"
        )
        val autoJs = com.example.isolation.IsolatedAiPersonaEngine.buildAutoStepJs(persona)
        assertTrue(autoJs.contains("slide to verify"))
        assertTrue(autoJs.contains("NEED_VISION_CAPTCHA"))
    }

    @Test
    fun `io exception triggers transient failover while auth errors do not`() {
        val ioErr = java.io.IOException("SSE chunk terminated unexpectedly")
        val authErr = IllegalStateException("HTTP 401 Invalid API Key")

        assertTrue(com.example.isolation.IsolatedAiPersonaEngine.isTransientVisionFailure(ioErr))
        assertFalse(com.example.isolation.IsolatedAiPersonaEngine.isTransientVisionFailure(authErr))

        assertTrue(com.example.isolation.IsolatedVisionUiNavigator.isTransientFailure(ioErr))
        assertFalse(com.example.isolation.IsolatedVisionUiNavigator.isTransientFailure(authErr))
    }

    @Test
    fun `autofill policy helper normalizes mm_dd_yyyy birthday, handles terms agree to all, and avoids stale inactive agent`() {
        assertEquals("09/05/1998", com.example.data.ai.AutoFillPolicyHelper.normalizeBirthdayMmDdYyyy("9-5-1998"))
        assertEquals("", com.example.data.ai.AutoFillPolicyHelper.normalizeBirthdayMmDdYyyy("02/31/1999"))
        assertEquals("", com.example.data.ai.AutoFillPolicyHelper.normalizeBirthdayMmDdYyyy("15/08/1995"))

        val parsed = com.example.data.ai.AutoFillPolicyHelper.parseBirthdayMmDdYyyy("08/15/1995")
        assertEquals(Triple(8, 15, 1995), parsed)

        val staleInactiveAssigned = com.example.data.local.AiAgentEntity(
            agentId = "old_disabled",
            agentName = "Old Agent",
            roleDescription = "Default",
            provider = "Groq",
            apiKey = "gsk_old",
            endpointUrl = "https://api.groq.com/openai/v1/chat/completions",
            modelName = "meta-llama/llama-4-scout-17b-16e-instruct",
            systemPrompt = "",
            isActive = false,
            isAutoFillAssigned = true
        )
        val freshActiveAgent = staleInactiveAssigned.copy(
            agentId = "new_active",
            agentName = "Fresh Agent",
            provider = "OpenAI GPT-4",
            apiKey = "sk-fresh-1234",
            endpointUrl = "https://api.openai.com/v1/chat/completions",
            isActive = true,
            isAutoFillAssigned = false
        )
        val chosenFresh = com.example.data.ai.AutoFillPolicyHelper.selectAutoFillAgent(
            listOf(staleInactiveAssigned, freshActiveAgent)
        )
        assertEquals("new_active", chosenFresh?.agentId)

        val customAgentConfig = com.example.isolation.CustomAiAgentConfig(
            agentId = "new_active",
            agentName = "My Custom Helper",
            provider = "OpenRouter",
            endpointUrl = "https://openrouter.ai/api/v1/chat/completions",
            apiKey = "sk-or-custom-999",
            modelName = "google/gemini-2.5-flash"
        )
        val resolvedPair = customAgentConfig.resolveEndpointAndKey()
        assertEquals("https://openrouter.ai/api/v1/chat/completions", resolvedPair?.first)
        assertEquals("sk-or-custom-999", resolvedPair?.second)

        val agentA = freshActiveAgent.copy(agentId = "a1", agentName = "Agent A", isAutoFillAssigned = false)
        val agentB = freshActiveAgent.copy(
            agentId = "a2",
            agentName = "Agent B",
            isAutoFillAssigned = true,
            canAutoFillPersona = false,
            canHandleCheckpoint282 = false,
            autoSubmitForms = false,
            customBirthdayDdMmYyyy = "11/21/1996"
        )
        val chosen = com.example.data.ai.AutoFillPolicyHelper.selectAutoFillAgent(listOf(agentA, agentB))
        assertEquals("a2", chosen?.agentId)

        val persona = com.example.isolation.IsolatedAiPersonaEngine.generateLocalFallbackPersona(
            emailOverride = "policy_check@vookmail.com",
            customBirthdayDdMmYyyy = "11/21/1996"
        )
        assertEquals(11, persona.dobMonth)
        assertEquals(21, persona.dobDay)
        assertEquals(1996, persona.dobYear)
        assertEquals("11/21/1996", persona.dobFormatted)

        val stepJs = com.example.isolation.IsolatedAiPersonaEngine.buildAutoStepJs(
            persona = persona,
            agentConfig = com.example.isolation.CustomAiAgentConfig(
                canAutoFillPersona = true,
                canAutoFillOtp = true,
                canSolveCaptcha = true,
                canHandleCheckpoint282 = false,
                canAutoTapAndDrag = false,
                autoSubmitForms = false
            )
        )
        assertTrue(stepJs.contains("ALLOW_SUBMIT = false"))
        assertTrue(stepJs.contains("ALLOW_282 = false"))
        assertTrue(stepJs.contains("Agree to all"))
        assertTrue(stepJs.contains("TERMS_AGREE_ALL"))
        assertTrue(stepJs.contains("isDisabledEl"))
        assertTrue(stepJs.contains("formattedDobMmDd"))
    }

    @Test
    fun `least used slot allocation prevents collisions and partition manager isolates clones`() = runTest {
        val spaces = listOf(
            VirtualSpaceEntity(spaceId = "s0", spaceName = "S0", processSlotIndex = 0),
            VirtualSpaceEntity(spaceId = "s2", spaceName = "S2", processSlotIndex = 2),
            VirtualSpaceEntity(spaceId = "s3", spaceName = "S3", processSlotIndex = 3)
        )
        assertEquals(1, com.example.ui.viewmodel.VaultViewModel.pickLeastUsedSlotIndex(spaces))
        val fullSpaces = spaces + VirtualSpaceEntity(spaceId = "s1", spaceName = "S1", processSlotIndex = 1)
        assertEquals(0, com.example.ui.viewmodel.VaultViewModel.pickLeastUsedSlotIndex(fullSpaces))

        val context = ApplicationProvider.getApplicationContext<Context>()
        val pm = ContainerPartitionManager(context)
        pm.initializeProfilePartition("app_clone_1", "prof_clone_1", "FB 1", "https://m.facebook.com")
        pm.initializeProfilePartition("app_clone_2", "prof_clone_2", "FB 2", "https://m.facebook.com")

        pm.writeRawCookiesToPartition("app_clone_1", "prof_clone_1", "https://m.facebook.com", "c_user=11111; xs=aaa")
        pm.writeRawCookiesToPartition("app_clone_2", "prof_clone_2", "https://m.facebook.com", "c_user=22222; xs=bbb")

        val c1 = pm.readProfileCookiesRaw("app_clone_1", "prof_clone_1")
        val c2 = pm.readProfileCookiesRaw("app_clone_2", "prof_clone_2")
        assertTrue(c1.contains("c_user=11111"))
        assertFalse(c1.contains("22222"))
        assertTrue(c2.contains("c_user=22222"))
        assertFalse(c2.contains("11111"))

        val clearDomJs = pm.buildDomStorageClearJs()
        assertTrue(clearDomJs.contains("localStorage.clear()"))
        assertTrue(clearDomJs.contains("sessionStorage.clear()"))
        assertTrue(clearDomJs.contains("indexedDB"))
    }

    @Test
    fun `facebook wall checker classifies live die and checkpoint responses accurately`() {
        assertEquals(
            "100088776655",
            com.example.data.accounts.FacebookWallChecker.resolveTargetUid(
                explicitUid = "",
                cookieString = "datr=xyz; c_user=100088776655; xs=tok"
            )
        )

        val liveGraph = com.example.data.accounts.FacebookWallChecker.classifyGraphPictureResponse(
            httpCode = 200,
            responseBody = """{"data":{"height":200,"is_silhouette":false,"url":"https://scontent.xx.fbcdn.net/v/pic.jpg","width":200}}"""
        )
        assertEquals(com.example.data.accounts.WallCheckVerdict.LIVE, liveGraph.first)

        val dieGraph = com.example.data.accounts.FacebookWallChecker.classifyGraphPictureResponse(
            httpCode = 404,
            responseBody = """{"error":{"message":"(#803) Some of the aliases you requested do not exist","code":803}}"""
        )
        assertEquals(com.example.data.accounts.WallCheckVerdict.DIE, dieGraph.first)

        val cpCookie = com.example.data.accounts.FacebookWallChecker.classifyCookieResponse(
            httpCode = 200,
            finalUrl = "https://m.facebook.com/checkpoint/828281030927956/",
            bodySnippet = "We suspended your account"
        )
        assertEquals(com.example.data.accounts.WallCheckVerdict.CHECKPOINT, cpCookie.first)

        val loginExpiredCookie = com.example.data.accounts.FacebookWallChecker.classifyCookieResponse(
            httpCode = 200,
            finalUrl = "https://m.facebook.com/login.php?next=me",
            bodySnippet = "Log in to Facebook"
        )
        assertEquals(com.example.data.accounts.WallCheckVerdict.DIE, loginExpiredCookie.first)

        val liveCookie = com.example.data.accounts.FacebookWallChecker.classifyCookieResponse(
            httpCode = 200,
            finalUrl = "https://m.facebook.com/profile.php",
            bodySnippet = "Welcome home"
        )
        assertEquals(com.example.data.accounts.WallCheckVerdict.LIVE, liveCookie.first)

        val dieWall = com.example.data.accounts.FacebookWallChecker.classifyPublicWallResponse(
            httpCode = 200,
            finalUrl = "https://m.facebook.com/profile.php?id=1000999",
            bodySnippet = "This content isn't available right now"
        )
        assertEquals(com.example.data.accounts.WallCheckVerdict.DIE, dieWall.first)
    }

    @Test
    fun `groq agent config resolves placeholders endpoints and vision models safely`() {
        assertEquals("", com.example.data.ai.GroqAgentConfig.sanitizeApiKey("GROQ_API_KEY_DEFAULT_VALUE"))
        assertEquals("", com.example.data.ai.GroqAgentConfig.sanitizeApiKey("   "))
        assertEquals("gsk_test_sample_key", com.example.data.ai.GroqAgentConfig.sanitizeApiKey("  gsk_test_sample_key  "))

        assertTrue(com.example.data.ai.GroqAgentConfig.isGroqProviderOrEndpoint("Groq", ""))
        assertTrue(
            com.example.data.ai.GroqAgentConfig.isGroqProviderOrEndpoint(
                provider = "Custom REST API",
                endpointUrl = "https://api.groq.com/openai/v1/chat/completions"
            )
        )
        assertFalse(
            com.example.data.ai.GroqAgentConfig.isGroqProviderOrEndpoint(
                provider = "OpenAI GPT-4",
                endpointUrl = "https://api.openai.com/v1/chat/completions"
            )
        )

        assertEquals(
            "llama-3.3-70b-versatile",
            com.example.data.ai.GroqAgentConfig.resolveVisionModel(
                endpointUrl = com.example.data.ai.GroqAgentConfig.GROQ_CHAT_COMPLETIONS_ENDPOINT,
                configuredModel = "llama-3.3-70b-versatile"
            )
        )
        assertEquals(
            "meta-llama/llama-4-maverick-17b-128e-instruct",
            com.example.data.ai.GroqAgentConfig.resolveVisionModel(
                endpointUrl = com.example.data.ai.GroqAgentConfig.GROQ_CHAT_COMPLETIONS_ENDPOINT,
                configuredModel = "meta-llama/llama-4-maverick-17b-128e-instruct"
            )
        )

        val resolvedConfig = com.example.isolation.CustomAiAgentConfig(
            agentName = "Groq",
            endpointUrl = "",
            apiKey = "gsk_custom_test",
            modelName = com.example.data.ai.GroqAgentConfig.GROQ_DEFAULT_VISION_MODEL
        ).resolveEndpointAndKey()
        assertEquals(com.example.data.ai.GroqAgentConfig.GROQ_CHAT_COMPLETIONS_ENDPOINT, resolvedConfig?.first)
        assertEquals("gsk_custom_test", resolvedConfig?.second)
    }

    @Test
    fun `vookmail otp extraction ignores email digits and parses inbox inspection payload`() {
        val emailOnlyText = "Inbox for alex.12345@vookmail.com — Facebook Copyright 2026. Waiting for messages..."
        assertEquals(null, com.example.isolation.IsolatedTempMailClient.extractOtpFromText(emailOnlyText))

        val fbPrefixBody = "To: alex.12345@vookmail.com\nFB-74920 is your Facebook confirmation code"
        assertEquals("74920", com.example.isolation.IsolatedTempMailClient.extractOtpFromText(fbPrefixBody))

        val contextBody = "Your verification code: 583910 (valid for 10 minutes)"
        assertEquals("583910", com.example.isolation.IsolatedTempMailClient.extractOtpFromText(contextBody))

        val inspectRaw = """"{\"text\":\"Facebook confirmation code FB-91827\",\"clickedRow\":true,\"clickedLabel\":\"Open mail\"}""""
        val (parsedText, clickedRow) = com.example.isolation.IsolatedTempMailClient.parseInspectInboxOtpResult(inspectRaw)
        assertTrue(clickedRow)
        assertEquals("91827", com.example.isolation.IsolatedTempMailClient.extractOtpFromText(parsedText))

        val inspectJs = com.example.isolation.IsolatedTempMailClient.buildInspectAndOpenInboxOtpJs()
        assertTrue(inspectJs.contains("clickedRow"))
        assertTrue(inspectJs.contains("openMailStrong"))
        assertTrue(com.example.isolation.IsolatedTempMailClient.buildSoftRefreshInboxJs().contains("refresh"))
    }

    @Test
    fun `ai persona engine handles post i agree creating account and otp auto submit scripts`() {
        val persona = com.example.isolation.IsolatedAiPersonaEngine.generateLocalFallbackPersona(
            emailOverride = "user.99881@vookmail.com"
        )
        val autoStepJs = com.example.isolation.IsolatedAiPersonaEngine.buildAutoStepJs(persona)
        assertTrue(autoStepJs.contains("CREATING_ACCOUNT"))
        assertTrue(autoStepJs.contains("singleOtpBoxes"))
        assertTrue(autoStepJs.contains("I agree"))
        assertTrue(autoStepJs.contains("/consent"))

        val fillOtpJs = com.example.isolation.IsolatedAiPersonaEngine.buildFillOtpJs("65432", autoSubmit = true)
        assertTrue(fillOtpJs.contains("65432"))
        assertTrue(fillOtpJs.contains("singleBoxes"))
        assertTrue(fillOtpJs.contains("smartClick(submitBtn)"))
    }

    @Test
    fun `facebook checkpoint 282 defaults to english across url headers spoof and js`() {
        assertEquals(
            "https://m.facebook.com/checkpoint/828281030927956/?locale=en_US",
            com.example.isolation.ShieldInjectionEngine.enforceFacebookEnglishUrl(
                "https://m.facebook.com/checkpoint/828281030927956/"
            )
        )
        assertEquals(
            "https://www.facebook.com/checkpoint/?next=home&locale=en_US",
            com.example.isolation.ShieldInjectionEngine.enforceFacebookEnglishUrl(
                "https://www.facebook.com/checkpoint/?next=home&locale=vi_VN"
            )
        )
        assertEquals(
            "https://static.xx.fbcdn.net/rsrc.php/v3/test.js",
            com.example.isolation.ShieldInjectionEngine.enforceFacebookEnglishUrl(
                "https://static.xx.fbcdn.net/rsrc.php/v3/test.js"
            )
        )

        val vnReport = com.example.isolation.GeoLocaleSyncEngine.evaluateConsistency(
            geoLocaleSyncEnabled = true,
            configuredCountryCode = "VN",
            vpnIp = "113.161.10.20",
            vpnCountryShort = "VN",
            vpnCountryLong = "Vietnam",
            containerSalt = "fb_282_test"
        )
        val fbHeaders = com.example.isolation.ShieldInjectionEngine.buildAcceptLanguageHeaders(
            geoProfile = vnReport.profile,
            forceEnglish = true
        )
        assertEquals("en-US,en;q=0.9", fbHeaders["Accept-Language"])

        val fbScript = com.example.isolation.ShieldInjectionEngine.buildShieldSpoofScript(
            preset = com.example.model.UserAgentPreset.GALAXY_S25_ULTRA,
            blockWebRtcLeak = true,
            dnsShieldEnabled = true,
            fingerprintShieldEnabled = true,
            containerSalt = "fb_282_test",
            geoProfile = vnReport.profile,
            forceEnglishLanguage = true
        )
        assertTrue(fbScript.contains("var __pvLang = 'en-US';"))
        assertTrue(fbScript.contains("Asia/Ho_Chi_Minh"))

        val forceEnJs = com.example.isolation.IsolatedAiPersonaEngine.buildForceEnglishJs()
        assertTrue(forceEnJs.contains("locale=en_US"))
        assertTrue(forceEnJs.contains("__pv_fb282_en_"))
        assertTrue(forceEnJs.contains("en-US"))
    }

    @Test
    fun `capability routing switches to authorized ai agent per form and serializes pool`() {
        val personaAndOtpAgent = com.example.isolation.CustomAiAgentConfig(
            agentId = "agent_form",
            agentName = "Groq Form Agent",
            provider = "Groq",
            endpointUrl = "https://api.groq.com/openai/v1/chat/completions",
            apiKey = "gsk_form_1234",
            modelName = "llama-3.3-70b-versatile",
            canAutoFillPersona = true,
            canAutoFillOtp = true,
            canSolveCaptcha = false,
            canHandleCheckpoint282 = false,
            canAutoTapAndDrag = true,
            isActive = true,
            isAutoFillAssigned = true
        )
        val captchaAnd282Agent = com.example.isolation.CustomAiAgentConfig(
            agentId = "agent_captcha",
            agentName = "OpenAI Vision 282",
            provider = "OpenAI GPT-4",
            endpointUrl = "https://api.openai.com/v1/chat/completions",
            apiKey = "sk-vision-9999",
            modelName = "gpt-4o",
            canAutoFillPersona = false,
            canAutoFillOtp = false,
            canSolveCaptcha = true,
            canHandleCheckpoint282 = true,
            canAutoTapAndDrag = false,
            isActive = true,
            isAutoFillAssigned = false
        )

        val serialized = com.example.isolation.CustomAiAgentConfig.toPoolJson(
            listOf(personaAndOtpAgent, captchaAnd282Agent)
        )
        val restoredPool = com.example.isolation.CustomAiAgentConfig.fromPoolJson(serialized)
        assertEquals(2, restoredPool.size)

        val chosenPersona = com.example.data.ai.AutoFillPolicyHelper.selectConfigForCapability(
            pool = restoredPool,
            primary = personaAndOtpAgent,
            capability = com.example.data.ai.AutoFillCapability.PERSONA
        )
        val chosenOtp = com.example.data.ai.AutoFillPolicyHelper.selectConfigForCapability(
            pool = restoredPool,
            primary = personaAndOtpAgent,
            capability = com.example.data.ai.AutoFillCapability.OTP
        )
        val chosenCaptcha = com.example.data.ai.AutoFillPolicyHelper.selectConfigForCapability(
            pool = restoredPool,
            primary = personaAndOtpAgent,
            capability = com.example.data.ai.AutoFillCapability.CAPTCHA
        )
        val chosen282 = com.example.data.ai.AutoFillPolicyHelper.selectConfigForCapability(
            pool = restoredPool,
            primary = personaAndOtpAgent,
            capability = com.example.data.ai.AutoFillCapability.CHECKPOINT_282
        )
        val chosenTap = com.example.data.ai.AutoFillPolicyHelper.selectConfigForCapability(
            pool = restoredPool,
            primary = personaAndOtpAgent,
            capability = com.example.data.ai.AutoFillCapability.TAP_DRAG
        )

        assertEquals("agent_form", chosenPersona?.agentId)
        assertEquals("agent_form", chosenOtp?.agentId)
        assertEquals("agent_captcha", chosenCaptcha?.agentId)
        assertEquals("agent_captcha", chosen282?.agentId)
        assertEquals("agent_form", chosenTap?.agentId)

        // Stage emission check in buildAutoStepJs
        val persona = com.example.isolation.IsolatedAiPersonaEngine.generateLocalFallbackPersona(
            emailOverride = "switch_check@vookmail.com"
        )
        val js = com.example.isolation.IsolatedAiPersonaEngine.buildAutoStepJs(persona, personaAndOtpAgent)
        assertTrue(js.contains("stage:'CAPTCHA'"))
        assertTrue(js.contains("stage:'CHECKPOINT_282'"))
        assertTrue(js.contains("stage:'OTP'"))
        assertTrue(js.contains("stage: 'PERSONA'"))
    }

    @Test
    fun `mlkit captcha solver extracts candidate text, crops region, and skips non-text challenges`() {
        val rawRect = """"{\"found\":true,\"leftNorm\":0.15,\"topNorm\":0.2,\"rightNorm\":0.85,\"bottomNorm\":0.45}""""
        val rect = com.example.isolation.MlKitCaptchaSolver.parseCaptchaCropRect(rawRect)
        assertNotNull(rect)
        assertTrue(rect!!.found)
        assertEquals(0.15f, rect.leftNorm, 0.001f)

        val bmp = android.graphics.Bitmap.createBitmap(200, 400, android.graphics.Bitmap.Config.ARGB_8888)
        val cropped = com.example.isolation.MlKitCaptchaSolver.cropBitmapToRect(bmp, rect)
        assertNotNull(cropped)
        assertTrue(cropped!!.width in 135..170)
        assertTrue(cropped.height in 95..135)
        cropped.recycle()
        bmp.recycle()

        // Candidate extraction rejects stop-words/years and keeps alphanumeric captcha codes
        val candidateFromCrop = com.example.isolation.MlKitCaptchaSolver.extractBestCaptchaCandidate(
            recognizedLines = listOf("Continue", "k 7 m P 2", "2026"),
            hasCroppedBox = true
        )
        assertEquals("k7mP2", candidateFromCrop)

        val candidateFull = com.example.isolation.MlKitCaptchaSolver.extractBestCaptchaCandidate(
            recognizedLines = listOf("Confirm", "Security Check", "X9bT4q", "English"),
            hasCroppedBox = false
        )
        assertEquals("X9bT4q", candidateFull)

        assertTrue(
            com.example.isolation.MlKitCaptchaSolver.isTextCaptchaCandidatePage(
                pageTextHint = "Confirm you're human. Type the text from the image.",
                cropRect = rect
            )
        )
        assertFalse(
            com.example.isolation.MlKitCaptchaSolver.isTextCaptchaCandidatePage(
                pageTextHint = "Slide to verify you're human",
                cropRect = null
            )
        )
        assertFalse(
            com.example.isolation.MlKitCaptchaSolver.isTextCaptchaCandidatePage(
                pageTextHint = "Upload a selfie of yourself",
                cropRect = null
            )
        )
    }

    @Test
    fun `mlkit numeric captcha reader extracts digits and prioritizes captcha over otp on numeric challenges`() {
        assertTrue(com.example.isolation.MlKitCaptchaSolver.isNumericChallengeHint("Enter the numbers shown in the image"))
        assertTrue(com.example.isolation.MlKitCaptchaSolver.isNumericChallengeHint("Vui lòng nhập các số bảo mật"))
        assertTrue(
            com.example.isolation.MlKitCaptchaSolver.isTextCaptchaCandidatePage(
                pageTextHint = "Enter the numbers you see below",
                cropRect = null
            )
        )

        val spacedDigits = com.example.isolation.MlKitCaptchaSolver.extractBestCaptchaCandidate(
            recognizedLines = listOf("5 8 2 9 1", "Continue"),
            hasCroppedBox = true,
            pageTextHint = "Enter the numbers"
        )
        assertEquals("58291", spacedDigits)

        // Four-digit number inside crop box with numeric prompt must not be discarded even if 1900..2099
        val fourDigitCrop = com.example.isolation.MlKitCaptchaSolver.extractBestCaptchaCandidate(
            recognizedLines = listOf("2024"),
            hasCroppedBox = true,
            pageTextHint = "Enter the numbers"
        )
        assertEquals("2024", fourDigitCrop)

        // Lookalike repair inside cropped numeric challenge (e.g. O -> 0)
        val repairedDigits = com.example.isolation.MlKitCaptchaSolver.extractBestCaptchaCandidate(
            recognizedLines = listOf("4O921"),
            hasCroppedBox = true,
            pageTextHint = "Type the numbers"
        )
        assertEquals("40921", repairedDigits)

        val extractedNums = com.example.isolation.MlKitCaptchaSolver.extractAllNumericTokens(
            recognizedLines = listOf("Code: 7 3 9 1 0", "Try 842"),
            hasCroppedBox = true
        )
        assertTrue(extractedNums.contains("73910"))
        assertTrue(extractedNums.contains("842"))

        // Verify 6-digit CAPTCHA extraction precision
        val sixDigitCaptcha = com.example.isolation.MlKitCaptchaSolver.extractBestCaptchaCandidate(
            recognizedLines = listOf("Please enter 739204", "Security check"),
            hasCroppedBox = true,
            pageTextHint = "Enter the 6-digit code"
        )
        assertEquals("739204", sixDigitCaptcha)

        // Verify buildFillCaptchaJs handles numeric inputs & buildAutoStepJs checks CAPTCHA before OTP
        val fillJs = com.example.isolation.IsolatedAiPersonaEngine.buildFillCaptchaJs("58291")
        assertTrue(fillJs.contains("i.type === 'number'"))
        assertTrue(fillJs.contains("i.type === 'tel'"))

        val persona = com.example.isolation.IsolatedAiPersonaEngine.generateLocalFallbackPersona(
            emailOverride = "num_cap@vookmail.com"
        )
        val stepJs = com.example.isolation.IsolatedAiPersonaEngine.buildAutoStepJs(persona)
        val captchaDetectIdx = stepJs.indexOf("hasSliderOrPuzzleCaptcha")
        val waitOtpIdx = stepJs.indexOf("action:'WAIT_OTP'")
        assertTrue(captchaDetectIdx in 1 until waitOtpIdx)
    }

    @Test
    fun `vookmail resource filter blocks heavy third-party ads while allowing vookmail host`() {
        assertFalse(
            com.example.isolation.IsolatedTempMailClient.shouldBlockAdOrHeavyThirdPartyResource(
                "https://www.vookmail.com/assets/app.js"
            )
        )
        assertTrue(
            com.example.isolation.IsolatedTempMailClient.shouldBlockAdOrHeavyThirdPartyResource(
                "https://pagead2.googlesyndication.com/pagead/js/adsbygoogle.js"
            )
        )
        assertTrue(
            com.example.isolation.IsolatedTempMailClient.shouldBlockAdOrHeavyThirdPartyResource(
                "https://securepubads.g.doubleclick.net/tag/js/gpt.js"
            )
        )
        assertFalse(
            com.example.isolation.IsolatedTempMailClient.shouldBlockAdOrHeavyThirdPartyResource(
                "about:blank"
            )
        )
    }

    @Test
    fun `mlkit ocr debug bus encodes receiver broadcast upserts pre-groq event and clears cleanly`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        com.example.isolation.MlKitOcrDebugBus.resetForTests()
        com.example.isolation.MlKitOcrDebugBus.clear(context)

        val preGroqEvent = com.example.isolation.MlKitOcrDebugEvent(
            eventId = "evt_ocr_1",
            timestampMs = 1_700_000_001_000L,
            slotIndex = 2,
            appName = "Facebook",
            pageUrl = "https://m.facebook.com/checkpoint/828281037927956/",
            usedCroppedRegion = true,
            cropSummary = "Crop(0.15,0.22..0.85,0.40)",
            rawRecognizedLines = listOf("Enter the numbers", "739204"),
            rawRecognizedNumbers = listOf("739204"),
            selectedCandidate = "739204",
            detectedNumber = "739204",
            mlKitReason = "Numeric crop match",
            phase = com.example.isolation.MlKitOcrHandoffPhase.OCR_RECOGNIZED_PRE_GROQ,
            targetAgentName = "Groq Llama 4 Scout Agent",
            targetAgentProvider = "Groq",
            targetAgentModel = "meta-llama/llama-4-scout-17b-16e-instruct",
            promptPayloadToAgent = "Ứng viên chính ML Kit đọc được: 739204. Các số ML Kit đọc được: 739204."
        )

        val receiver = com.example.isolation.MlKitOcrDebugReceiver()
        val preIntent = android.content.Intent(com.example.isolation.MlKitOcrDebugBus.ACTION_MLKIT_OCR_DEBUG_EVENT).apply {
            putExtra(com.example.isolation.MlKitOcrDebugBus.EXTRA_EVENT_JSON, preGroqEvent.toJsonString())
        }
        receiver.onReceive(context, preIntent)

        val afterPre = com.example.isolation.MlKitOcrDebugBus.events.value
        assertEquals(1, afterPre.size)
        assertEquals(com.example.isolation.MlKitOcrHandoffPhase.OCR_RECOGNIZED_PRE_GROQ, afterPre.first().phase)
        assertEquals(listOf("739204"), afterPre.first().rawRecognizedNumbers)
        assertEquals(listOf("Enter the numbers", "739204"), afterPre.first().rawRecognizedLines)

        // Update same eventId after Groq responds
        val groqDoneEvent = preGroqEvent.copy(
            phase = com.example.isolation.MlKitOcrHandoffPhase.GROQ_AGENT_RESPONDED,
            agentResponseSummary = "type=TEXT_CAPTCHA • text='739204'"
        )
        val postIntent = android.content.Intent(com.example.isolation.MlKitOcrDebugBus.ACTION_MLKIT_OCR_DEBUG_EVENT).apply {
            putExtra(com.example.isolation.MlKitOcrDebugBus.EXTRA_EVENT_JSON, groqDoneEvent.toJsonString())
        }
        receiver.onReceive(context, postIntent)

        val afterGroq = com.example.isolation.MlKitOcrDebugBus.events.value
        assertEquals(1, afterGroq.size)
        assertEquals(com.example.isolation.MlKitOcrHandoffPhase.GROQ_AGENT_RESPONDED, afterGroq.first().phase)
        assertTrue(afterGroq.first().agentResponseSummary.contains("739204"))

        // Verify persistence across process re-init
        com.example.isolation.MlKitOcrDebugBus.resetForTests()
        com.example.isolation.MlKitOcrDebugBus.init(context)
        assertEquals(1, com.example.isolation.MlKitOcrDebugBus.events.value.size)

        // Verify pause drops new incoming events
        com.example.isolation.MlKitOcrDebugBus.setPaused(context, true)
        val ignoredEvent = preGroqEvent.copy(eventId = "evt_ocr_2", timestampMs = 1_700_000_002_000L)
        com.example.isolation.MlKitOcrDebugBus.recordEvent(context, ignoredEvent)
        assertEquals(1, com.example.isolation.MlKitOcrDebugBus.events.value.size)

        com.example.isolation.MlKitOcrDebugBus.setPaused(context, false)
        com.example.isolation.MlKitOcrDebugBus.clear(context)
        assertTrue(com.example.isolation.MlKitOcrDebugBus.events.value.isEmpty())
    }

    @Test
    fun `ai model catalog derives models endpoints parses free and vision models and fetches via http`() = runTest {
        assertEquals(
            "https://api.groq.com/openai/v1/models",
            com.example.data.ai.AiModelCatalogClient.deriveModelsEndpointUrl(
                "https://api.groq.com/openai/v1/chat/completions",
                "Groq"
            )
        )
        assertEquals(
            "https://openrouter.ai/api/v1/models",
            com.example.data.ai.AiModelCatalogClient.deriveModelsEndpointUrl(
                "https://openrouter.ai/api/v1",
                "OpenRouter"
            )
        )
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/openai/models",
            com.example.data.ai.AiModelCatalogClient.deriveModelsEndpointUrl(
                "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions",
                "Gemini (OpenAI)"
            )
        )

        val openRouterJson = """
            {
              "data": [
                {
                  "id": "openai/gpt-4o",
                  "name": "GPT-4o",
                  "context_length": 128000,
                  "pricing": { "prompt": "0.0000025", "completion": "0.00001" },
                  "architecture": { "modality": "text+image->text" }
                },
                {
                  "id": "google/gemma-3-27b-it:free",
                  "name": "Gemma 3 27B (free)",
                  "context_length": 96000,
                  "pricing": { "prompt": "0", "completion": "0" },
                  "architecture": { "modality": "text+image->text" }
                },
                {
                  "id": "deepseek/deepseek-r1-0528:free",
                  "name": "DeepSeek R1",
                  "context_length": 163840,
                  "pricing": { "prompt": "0", "completion": "0" },
                  "architecture": { "modality": "text->text" }
                },
                {
                  "id": "openai/whisper-large-v3",
                  "name": "Whisper"
                }
              ]
            }
        """.trimIndent()

        val parsed = com.example.data.ai.AiModelCatalogClient.parseModelsJsonResponse(
            bodyStr = openRouterJson,
            modelsEndpointUrl = "https://openrouter.ai/api/v1/models",
            providerHint = "OpenRouter"
        )
        assertEquals(3, parsed.size) // whisper excluded
        val freeModels = parsed.filter { it.isFree }
        assertEquals(2, freeModels.size)
        // Free + Vision sorts first
        assertEquals("google/gemma-3-27b-it:free", freeModels.first().id)
        assertTrue(freeModels.first().supportsVision)
        assertFalse(parsed.first { it.id == "openai/gpt-4o" }.isFree)

        // Verify live HTTP GET against a loopback ServerSocket
        val server = java.net.ServerSocket(0)
        val port = server.localPort
        val serverThread = Thread {
            server.accept().use { sock ->
                val reader = sock.getInputStream().bufferedReader()
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.isEmpty()) break
                }
                val bytes = openRouterJson.toByteArray(Charsets.UTF_8)
                val out = sock.getOutputStream()
                out.write(
                    ("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n")
                        .toByteArray(Charsets.US_ASCII)
                )
                out.write(bytes)
                out.flush()
            }
        }
        serverThread.start()
        try {
            val fetchRes = com.example.data.ai.AiModelCatalogClient.fetchModelsFromEndpoint(
                modelsOrChatUrl = "http://127.0.0.1:$port/api/v1/chat/completions",
                rawApiKey = "",
                provider = "OpenRouter"
            )
            assertTrue(fetchRes.fetchedFromNetwork)
            assertFalse(fetchRes.isError)
            assertEquals("http://127.0.0.1:$port/api/v1/models", fetchRes.modelsEndpointUrl)
            assertEquals(3, fetchRes.models.size)
        } finally {
            serverThread.join(3000L)
            server.close()
        }
    }

    @Test
    fun `webview stability helper detects virtualized emulators selects safe layer and guards shield idempotency`() {
        assertTrue(
            com.example.isolation.WebViewStabilityHelper.isVirtualizedEmulatorEnvironment(
                fingerprint = "google/sdk_gphone64_x86_64/emu64xa:15/AP31/123:userdebug/dev-keys",
                hardware = "ranchu",
                model = "sdk_gphone64_x86_64",
                product = "sdk_gphone64_x86_64",
                brand = "google"
            )
        )
        assertTrue(
            com.example.isolation.WebViewStabilityHelper.isVirtualizedEmulatorEnvironment(
                fingerprint = "generic_x86_64/aosp/generic:14/test-keys",
                hardware = "goldfish",
                model = "Android SDK built for x86_64",
                product = "aosp_x86_64",
                brand = "Android"
            )
        )
        assertFalse(
            com.example.isolation.WebViewStabilityHelper.isVirtualizedEmulatorEnvironment(
                fingerprint = "google/caiman/caiman:15/AP4A.250105.002/12701944:user/release-keys",
                hardware = "caiman",
                model = "Pixel 9 Pro",
                product = "caiman",
                brand = "google"
            )
        )

        assertEquals(
            android.view.View.LAYER_TYPE_SOFTWARE,
            com.example.isolation.WebViewStabilityHelper.resolveRecommendedLayerType(
                forceSoftware = false,
                isOffscreenOrHidden = false,
                isEmulator = true
            )
        )
        assertEquals(
            android.view.View.LAYER_TYPE_SOFTWARE,
            com.example.isolation.WebViewStabilityHelper.resolveRecommendedLayerType(
                forceSoftware = false,
                isOffscreenOrHidden = true,
                isEmulator = false
            )
        )
        assertEquals(
            android.view.View.LAYER_TYPE_SOFTWARE,
            com.example.isolation.WebViewStabilityHelper.resolveRecommendedLayerType(
                forceSoftware = true,
                isOffscreenOrHidden = false,
                isEmulator = false
            )
        )
        assertEquals(
            android.view.View.LAYER_TYPE_NONE,
            com.example.isolation.WebViewStabilityHelper.resolveRecommendedLayerType(
                forceSoftware = false,
                isOffscreenOrHidden = false,
                isEmulator = false
            )
        )

        val script = com.example.isolation.ShieldInjectionEngine.buildShieldSpoofScript(
            preset = com.example.model.UserAgentPreset.GALAXY_S26_ULTRA,
            blockWebRtcLeak = true,
            dnsShieldEnabled = true,
            fingerprintShieldEnabled = true,
            containerSalt = "slot_0_fb"
        )
        assertTrue(script.contains("if (window.__pvShieldApplied === 'slot_0_fb') return;"))
        assertTrue(script.contains("window.__pvShieldApplied = 'slot_0_fb';"))
    }

    @Test
    fun `isolated process bridge builds distinct slot intents with autoStartAi and task flags`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val bridge = com.example.isolation.IsolatedProcessBridge(context)

        val expectedActivities = listOf(
            com.example.isolation.IsolatedContainerSlot0Activity::class.java.name,
            com.example.isolation.IsolatedContainerSlot1Activity::class.java.name,
            com.example.isolation.IsolatedContainerSlot2Activity::class.java.name,
            com.example.isolation.IsolatedContainerSlot3Activity::class.java.name
        )

        expectedActivities.forEachIndexed { slot, expectedClass ->
            val app = com.example.data.local.ClonedAppEntity(
                appId = "app_fb_$slot",
                spaceId = "space_$slot",
                blueprintKey = "facebook",
                displayName = "Facebook",
                packageName = "com.facebook.katana",
                launchUrl = "https://m.facebook.com/?locale=en_US",
                accentHex = 0xFF1877F2,
                partitionRootPath = "/tmp/p_$slot",
                isolatedSlotIndex = slot,
                isolatedToken = "tok_$slot",
                activeProfileId = "prof_$slot"
            )
            val profile = com.example.data.local.ContainerProfileEntity(
                profileId = "prof_$slot",
                appId = "app_fb_$slot",
                profileName = "Auto Acc $slot",
                aliasHandle = "@fb_$slot",
                partitionSuffix = "suf_$slot",
                avatarColorHex = 0xFF1877F2,
                userAgentPreset = com.example.model.UserAgentPreset.GALAXY_S26_ULTRA.name,
                isActive = true
            )

            val (resolvedSlot, intent) = bridge.buildIsolatedContainerIntent(
                app = app,
                profile = profile,
                vpnCountry = "Japan",
                vpnIp = "203.0.113.$slot",
                vpnCountryShort = "JP",
                autoStartAi = true
            )

            assertEquals(slot, resolvedSlot)
            assertEquals(expectedClass, intent.component?.className)
            assertTrue(
                intent.getBooleanExtra(
                    com.example.isolation.BaseIsolatedContainerActivity.EXTRA_AUTO_START_AI,
                    false
                )
            )
            assertTrue((intent.flags and android.content.Intent.FLAG_ACTIVITY_NEW_TASK) != 0)
            assertTrue((intent.flags and android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP) != 0)
            assertEquals(
                "https://m.facebook.com/?locale=en_US",
                intent.getStringExtra(com.example.isolation.BaseIsolatedContainerActivity.EXTRA_LAUNCH_URL)
            )
        }
    }

    @Test
    fun `pickUnassignedVpnServer handles AUTO country and enforces unique IP selection`() {
        fun sampleServer(ip: String, host: String, countryLong: String, countryShort: String, ping: Int, score: Long) =
            com.example.data.local.VpnServerEntity(
                ip = ip,
                hostName = host,
                score = score,
                pingMs = ping,
                speedMbps = 50.0,
                countryLong = countryLong,
                countryShort = countryShort,
                numSessions = 10,
                uptimeSeconds = 86_400L,
                totalUsers = 500L,
                logType = "2weeks",
                operatorName = "VPNGate",
                message = "",
                ovpnPort = 1194,
                ovpnProto = "TCP",
                ovpnCipher = "AES-128-CBC",
                ovpnConfigDecoded = "remote $ip 1194\nproto tcp"
            )

        val pool = listOf(
            sampleServer("198.51.100.10", "vpn-jp-1", "Japan", "JP", 25, 900_000L),
            sampleServer("198.51.100.20", "vpn-kr-1", "Korea Republic of", "KR", 18, 800_000L)
        )

        val autoPick = com.example.ui.viewmodel.VaultViewModel.pickUnassignedVpnServer(
            pool = pool,
            occupiedIps = emptySet(),
            preferredCountryCode = "AUTO"
        )
        assertEquals("198.51.100.20", autoPick?.ip)

        val jpPick = com.example.ui.viewmodel.VaultViewModel.pickUnassignedVpnServer(
            pool = pool,
            occupiedIps = emptySet(),
            preferredCountryCode = "JP"
        )
        assertEquals("198.51.100.10", jpPick?.ip)

        val noneLeft = com.example.ui.viewmodel.VaultViewModel.pickUnassignedVpnServer(
            pool = pool,
            occupiedIps = setOf("198.51.100.10", "198.51.100.20"),
            preferredCountryCode = "JP"
        )
        assertNull(noneLeft)
    }

    @Test
    fun `batchCreateSpacesAndRegisterFacebook creates spaces clones Facebook assigns unique VPN and prepares openCount AI targets`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val db = PrismVaultDatabase.getInstance(app)

        fun jpServer(ip: String, host: String, ping: Int, score: Long) =
            com.example.data.local.VpnServerEntity(
                ip = ip,
                hostName = host,
                score = score,
                pingMs = ping,
                speedMbps = 45.0,
                countryLong = "Japan",
                countryShort = "JP",
                numSessions = 4,
                uptimeSeconds = 86_400L,
                totalUsers = 200L,
                logType = "2weeks",
                operatorName = "VPNGate",
                message = "",
                ovpnPort = 1194,
                ovpnProto = "TCP",
                ovpnCipher = "AES-128-CBC",
                ovpnConfigDecoded = "remote $ip 1194\nproto tcp"
            )

        val seededServers = listOf(
            jpServer("203.0.113.11", "jp-node-1", 20, 1000L),
            jpServer("203.0.113.12", "jp-node-2", 24, 950L),
            jpServer("203.0.113.13", "jp-node-3", 30, 900L)
        )
        db.vpnServerDao().replaceAll(seededServers)

        val vm = com.example.ui.viewmodel.VaultViewModel(app)
        var capturedPrimaryVpnSpace: VirtualSpaceEntity? = null
        var capturedLaunchTargets: List<com.example.ui.viewmodel.BatchSpaceLaunchTarget> = emptyList()
        var callbackInvoked = false

        vm.batchCreateSpacesAndRegisterFacebook(
            createCount = 3,
            openCount = 2,
            preferredCountry = "JP"
        ) { primaryVpnSpace, launchTargets ->
            capturedPrimaryVpnSpace = primaryVpnSpace
            capturedLaunchTargets = launchTargets
            callbackInvoked = true
        }

        val deadline = System.currentTimeMillis() + 8_000L
        while (!callbackInvoked && System.currentTimeMillis() < deadline) {
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            kotlinx.coroutines.delay(50L)
        }

        assertTrue(callbackInvoked)
        assertNotNull(capturedPrimaryVpnSpace)
        assertEquals(2, capturedLaunchTargets.size)
        assertEquals(setOf(0, 1), capturedLaunchTargets.map { it.space.processSlotIndex }.toSet())
        assertTrue(capturedLaunchTargets.all { it.app.packageName == "com.facebook.katana" })
        assertTrue(capturedLaunchTargets.all { it.app.launchUrl.contains("m.facebook.com") })

        val batchSpaces = db.virtualSpaceDao().getAllSpacesOnce().filter { it.spaceId.startsWith("space_batch_") }
        assertTrue(batchSpaces.size >= 3)
        val batchIps = batchSpaces.mapNotNull { it.boundVpnIp }
        assertEquals(batchIps.size, batchIps.toSet().size)
    }

    @Test
    fun `auto step js detects select your pronoun sheet and chooses 1 of 3 rows before gender radios`() {
        val femalePersona = com.example.isolation.IsolatedAiPersonaEngine.generateLocalFallbackPersona(
            emailOverride = "pronoun@vookmail.com"
        ).copy(gender = "Female")
        val js = com.example.isolation.IsolatedAiPersonaEngine.buildAutoStepJs(femalePersona)

        val pronounIdx = js.indexOf("hasPronounSheet")
        val genderIdx = js.indexOf("var genderRadios")
        assertTrue(pronounIdx in 1 until genderIdx)
        assertTrue(js.contains("select your pronoun"))
        assertTrue(js.contains("wish her a happy birthday"))
        assertTrue(js.contains("wish him a happy birthday"))
        assertTrue(js.contains("wish them a happy birthday"))
        assertTrue(js.contains("action:'PRONOUN_SELECTED'"))
    }

    @Test
    fun `shield device identity builds valid serial luhn imei phone network software info and injects into script`() {
        fun isValidLuhn(digits: String): Boolean {
            if (digits.length != 15 || !digits.all { it.isDigit() }) return false
            var sum = 0
            for (i in digits.indices) {
                val d = digits[i] - '0'
                val fromRight = digits.length - 1 - i
                val v = if (fromRight % 2 == 1) {
                    val doubled = d * 2
                    if (doubled > 9) doubled - 9 else doubled
                } else {
                    d
                }
                sum += v
            }
            return sum % 10 == 0
        }

        val vnGeo = com.example.isolation.GeoLocaleSyncEngine.evaluateConsistency(
            geoLocaleSyncEnabled = true,
            configuredCountryCode = "VN",
            vpnIp = "14.231.18.42",
            vpnCountryShort = "VN",
            vpnCountryLong = "Vietnam",
            containerSalt = "space_vn_1"
        ).profile

        val jpGeo = com.example.isolation.GeoLocaleSyncEngine.evaluateConsistency(
            geoLocaleSyncEnabled = true,
            configuredCountryCode = "JP",
            vpnIp = "219.100.37.88",
            vpnCountryShort = "JP",
            vpnCountryLong = "Japan",
            containerSalt = "space_jp_1"
        ).profile

        val vnIdentity = com.example.isolation.ShieldInjectionEngine.buildDeviceIdentity(
            preset = com.example.model.UserAgentPreset.GALAXY_S26_ULTRA,
            containerSalt = "space_vn_1",
            geoProfile = vnGeo,
            dnsShieldEnabled = true,
            vpnIp = "14.231.18.42"
        )
        val vnIdentityOtherSalt = com.example.isolation.ShieldInjectionEngine.buildDeviceIdentity(
            preset = com.example.model.UserAgentPreset.GALAXY_S26_ULTRA,
            containerSalt = "space_vn_2",
            geoProfile = vnGeo,
            dnsShieldEnabled = true,
            vpnIp = "14.231.18.42"
        )
        val jpIdentity = com.example.isolation.ShieldInjectionEngine.buildDeviceIdentity(
            preset = com.example.model.UserAgentPreset.PIXEL_10_PRO_XL,
            containerSalt = "space_jp_1",
            geoProfile = jpGeo,
            dnsShieldEnabled = false,
            vpnIp = "219.100.37.88"
        )

        // Serial, Luhn IMEI 1 & 2, Android ID uniqueness
        assertTrue(vnIdentity.serialNumber.length >= 10)
        assertTrue(vnIdentity.serialNumber.startsWith("R"))
        assertTrue(isValidLuhn(vnIdentity.imei1))
        assertTrue(isValidLuhn(vnIdentity.imei2))
        assertFalse(vnIdentity.imei1 == vnIdentity.imei2)
        assertEquals(16, vnIdentity.androidId.length)
        assertFalse(vnIdentity.serialNumber == vnIdentityOtherSalt.serialNumber)
        assertFalse(vnIdentity.imei1 == vnIdentityOtherSalt.imei1)

        // Phone, SIM & Carrier region coherence
        assertTrue(vnIdentity.phoneNumber.startsWith("+84 "))
        assertTrue(vnIdentity.carrierName in listOf("Viettel", "Vinaphone", "MobiFone"))
        assertEquals("vn", vnIdentity.isoCountry)
        assertEquals(19, vnIdentity.iccid.length)
        assertEquals(15, vnIdentity.imsi.length)

        assertTrue(jpIdentity.phoneNumber.startsWith("+81 "))
        assertTrue(jpIdentity.carrierName in listOf("NTT DOCOMO", "SoftBank", "au KDDI"))
        assertEquals("jp", jpIdentity.isoCountry)

        // Network & Software Info completeness
        assertEquals("14.231.18.42", vnIdentity.publicIp)
        assertTrue(vnIdentity.localIp.startsWith("192.168."))
        assertTrue(vnIdentity.macAddress.startsWith("02:"))
        assertTrue(vnIdentity.wifiSsid.startsWith("HomeWiFi_5G_"))
        assertTrue(vnIdentity.dnsServers.contains("1.1.1.1"))
        assertTrue(jpIdentity.dnsServers.contains("Carrier"))

        assertTrue(vnIdentity.buildId.isNotBlank())
        assertTrue(vnIdentity.buildFingerprint.contains("user/release-keys"))
        assertTrue(vnIdentity.securityPatch.matches(Regex("\\d{4}-\\d{2}-\\d{2}")))
        assertTrue(vnIdentity.basebandVersion.isNotBlank())
        assertTrue(vnIdentity.kernelVersion.contains("android"))
        assertTrue(vnIdentity.bootloaderVersion.isNotBlank())
        assertTrue(vnIdentity.osSkin.contains("One UI"))
        assertTrue(vnIdentity.webViewEngine.contains("WebView"))

        // Script injection carries the exact identity fields
        val script = com.example.isolation.ShieldInjectionEngine.buildShieldSpoofScript(
            preset = com.example.model.UserAgentPreset.GALAXY_S26_ULTRA,
            blockWebRtcLeak = true,
            dnsShieldEnabled = true,
            fingerprintShieldEnabled = true,
            containerSalt = "space_vn_1",
            geoProfile = vnGeo,
            vpnIp = "14.231.18.42"
        )
        assertTrue(script.contains("window.__prismHardware"))
        assertTrue(script.contains("window.__prismPhone"))
        assertTrue(script.contains("window.__prismAndroid"))
        assertTrue(script.contains("window.__prismNetwork"))
        assertTrue(script.contains("window.__prismDeviceIdentity"))
        assertTrue(script.contains(vnIdentity.serialNumber))
        assertTrue(script.contains(vnIdentity.imei1))
        assertTrue(script.contains(vnIdentity.phoneNumber))
        assertTrue(script.contains(vnIdentity.buildId))
        assertTrue(script.contains("14.231.18.42"))
    }

    @Test
    fun `vookmail session verification flag and inbox filter protect against email rotation`() {
        val unverified = com.example.isolation.TempMailboxSession(address = "pending@vookmail.com")
        assertFalse(unverified.isLiveVerified)

        val verified = com.example.isolation.TempMailboxSession(
            address = "stable_user_77@vookmail.com",
            isLiveVerified = true
        )
        assertTrue(verified.isLiveVerified)

        val extractJs = com.example.isolation.IsolatedTempMailClient.buildExtractVookMailJs()
        assertTrue(extractJs.contains("[class*=\"inbox\" i]"))
        assertTrue(extractJs.contains("[class*=\"mail-list\" i]"))
        assertTrue(extractJs.contains("table, tbody, tr"))

        val softRefreshJs = com.example.isolation.IsolatedTempMailClient.buildSoftRefreshInboxJs()
        assertTrue(softRefreshJs.contains("refresh|reload|check|sync|update"))
    }

    @Test
    fun `human like form engine generates single step plans parses coordinates and types per character`() {
        val persona = com.example.isolation.IsolatedAiPersonaEngine.generateLocalFallbackPersona(
            emailOverride = "human_step_test@vookmail.com"
        )
        val inspectJs = com.example.isolation.IsolatedAiPersonaEngine.buildInspectNextHumanStepJs(persona)
        assertTrue(inspectJs.contains("HUMAN_TYPE_FIELD"))
        assertTrue(inspectJs.contains("HUMAN_SELECT_VALUE"))
        assertTrue(inspectJs.contains("HUMAN_TAP_AND_ADVANCE"))
        assertTrue(inspectJs.contains("data-pv-human-target"))
        assertTrue(inspectJs.contains("human_step_test@vookmail.com"))

        val rawPlanJson = "\"{\\\"action\\\":\\\"HUMAN_TYPE_FIELD\\\",\\\"stage\\\":\\\"PERSONA\\\",\\\"detail\\\":\\\"Typing email\\\",\\\"targetId\\\":\\\"pv_h_3\\\",\\\"fieldLabel\\\":\\\"Email\\\",\\\"valueToType\\\":\\\"human_step_test@vookmail.com\\\",\\\"tapXNorm\\\":0.48,\\\"tapYNorm\\\":0.36,\\\"needsScrollWait\\\":true}\""
        val plan = com.example.isolation.IsolatedAiPersonaEngine.parseHumanFormStepPlan(rawPlanJson)
        assertNotNull(plan)
        assertEquals("HUMAN_TYPE_FIELD", plan!!.action)
        assertEquals("PERSONA", plan.stage)
        assertEquals("pv_h_3", plan.targetId)
        assertEquals("Email", plan.fieldLabel)
        assertEquals("human_step_test@vookmail.com", plan.valueToType)
        assertEquals(0.48f, plan.tapXNorm, 0.001f)
        assertEquals(0.36f, plan.tapYNorm, 0.001f)
        assertTrue(plan.needsScrollWait)

        assertNull(com.example.isolation.IsolatedAiPersonaEngine.parseHumanFormStepPlan("null"))

        val charJs = com.example.isolation.IsolatedAiPersonaEngine.buildTypeSingleCharToTargetJs(
            targetId = "pv_h_3",
            fullValueSoFar = "hu",
            charStr = "u"
        )
        assertTrue(charJs.contains("var tid = \"pv_h_3\";"))
        assertTrue(charJs.contains("KeyboardEvent('keydown'"))
        assertTrue(charJs.contains("InputEvent('beforeinput'"))
        assertTrue(charJs.contains("InputEvent('input'"))
        assertTrue(charJs.contains("KeyboardEvent('keyup'"))

        val focusJs = com.example.isolation.IsolatedAiPersonaEngine.buildFocusOrCheckTargetJs("pv_h_3")
        assertTrue(focusJs.contains("var tid = \"pv_h_3\";"))
        assertTrue(focusJs.contains("FocusEvent('focusin'"))

        val finishJs = com.example.isolation.IsolatedAiPersonaEngine.buildFinishFieldTypingJs("pv_h_3")
        assertTrue(finishJs.contains("new Event('change'"))
        assertTrue(finishJs.contains("new Event('blur'"))

        val selectJs = com.example.isolation.IsolatedAiPersonaEngine.buildSetSelectOrDateValueJs("pv_h_4", "1998-05-12")
        assertTrue(selectJs.contains("setNative(el, \"1998-05-12\")"))

        val clickJs = com.example.isolation.IsolatedAiPersonaEngine.buildClickTargetByIdJs("pv_h_5")
        assertTrue(clickJs.contains("smartClick(el)"))

        val ensureJs = com.example.isolation.IsolatedAiPersonaEngine.buildEnsureTargetClickedAfterTouchJs("pv_h_6", "GENDER_SELECTED")
        assertTrue(ensureJs.contains("\"GENDER_SELECTED\""))

        assertTrue(inspectJs.contains("isAskingMobileScreen"))
        assertTrue(inspectJs.contains("isMobileOnlyInput"))
        assertTrue(inspectJs.contains("Sign up with e-?mail"))
        assertTrue(inspectJs.contains("Đăng ký bằng (?:địa chỉ )?e-?mail"))

        val autoJs = com.example.isolation.IsolatedAiPersonaEngine.buildAutoStepJs(persona)
        assertTrue(autoJs.contains("isAskingMobileScreen"))
        assertTrue(autoJs.contains("isMobileOnlyInput"))

        val ensureSwitchEmailJs = com.example.isolation.IsolatedAiPersonaEngine.buildEnsureTargetClickedAfterTouchJs("pv_h_7", "SWITCH_TO_EMAIL")
        assertTrue(ensureSwitchEmailJs.contains("SWITCH_TO_EMAIL"))
        assertTrue(ensureSwitchEmailJs.contains("alreadyEmail"))
    }

    @Test
    fun `ml kit captcha solver scans full form extracts spaced and lookalike 6 digits and builds inverted variant`() {
        val solver = com.example.isolation.MlKitCaptchaSolver

        // Spaced 6-digit CAPTCHA on full-form OCR (no cropped box)
        assertEquals(
            "482913",
            solver.extractBestCaptchaCandidate(
                recognizedLines = listOf("Confirm you're human", "Enter the numbers", "4 8 2 9 1 3", "Continue"),
                hasCroppedBox = false,
                pageTextHint = "Confirm you're human Enter the numbers"
            )
        )

        // Hyphenated 6-digit CAPTCHA
        assertEquals(
            "739204",
            solver.extractBestCaptchaCandidate(
                recognizedLines = listOf("Security check 2026", "739-204"),
                hasCroppedBox = false,
                pageTextHint = "Security check"
            )
        )

        // Lookalike character repair on full form when >= 2 real digits exist
        assertEquals(
            "482913",
            solver.extractBestCaptchaCandidate(
                recognizedLines = listOf("Enter the characters", "4B29I3", "Submit"),
                hasCroppedBox = false,
                pageTextHint = "Enter the characters"
            )
        )

        // Cross-line 6-digit reconstruction on cropped CAPTCHA box
        assertEquals(
            "615429",
            solver.extractBestCaptchaCandidate(
                recognizedLines = listOf("615", "429"),
                hasCroppedBox = true,
                pageTextHint = "Enter the numbers"
            )
        )

        // Extract all numeric tokens includes spaced 6-digit normalization
        val nums = solver.extractAllNumericTokens(
            recognizedLines = listOf("Code 2026", "5 9 1 8 2 4"),
            hasCroppedBox = false
        )
        assertTrue(nums.contains("591824"))

        // Locate JS supports role=img and backgroundImage
        val locateJs = solver.buildLocateCaptchaImageRectJs()
        assertTrue(locateJs.contains("backgroundImage"))
        assertTrue(locateJs.contains("[role=\"img\"]"))

        // Enhanced OCR variants include inverted pass
        val sampleBmp = android.graphics.Bitmap.createBitmap(120, 40, android.graphics.Bitmap.Config.ARGB_8888)
        val variants = solver.buildEnhancedOcrVariants(sampleBmp, includeInverted = true)
        assertEquals(4, variants.size)
        variants.forEach { if (!it.isRecycled) it.recycle() }
        if (!sampleBmp.isRecycled) sampleBmp.recycle()
    }

    @Test
    fun `ai persona engine prioritizes create new account on login and handles incorrect password try again for otp`() {
        val persona = com.example.isolation.IsolatedAiPersonaEngine.generateLocalFallbackPersona(
            emailOverride = "otp_recover@vookmail.com"
        )

        val inspectJs = com.example.isolation.IsolatedAiPersonaEngine.buildInspectNextHumanStepJs(persona)
        val autoJs = com.example.isolation.IsolatedAiPersonaEngine.buildAutoStepJs(persona)

        // Login / Forgotten password detection + Create new account targeting
        assertTrue(inspectJs.contains("forgot(?:ten)?\\s*password|forgot\\s*account"))
        assertTrue(inspectJs.contains("Create new Facebook account"))
        assertTrue(inspectJs.contains("CLICKED_CREATE"))
        assertTrue(autoJs.contains("forgot(?:ten)?\\s*password|forgot\\s*account"))
        assertTrue(autoJs.contains("CLICKED_CREATE"))

        // Guard against typing registration email into login input
        assertTrue(inspectJs.contains("if(isMobileOnlyInput(i) || hasLoginUi) return false;"))
        assertTrue(autoJs.contains("if(isMobileOnlyInput(i) || hasLoginUi) return false;"))

        // Post-"I agree" Incorrect password -> Try again & Refresh for OTP
        assertTrue(inspectJs.contains("INCORRECT_PWD_TRY_AGAIN"))
        assertTrue(inspectJs.contains("REFRESH_FOR_OTP"))
        assertTrue(inspectJs.contains("incorrect password|password.*is incorrect"))
        assertTrue(autoJs.contains("INCORRECT_PWD_TRY_AGAIN"))
        assertTrue(autoJs.contains("REFRESH_FOR_OTP"))

        // Post-touch click confirmation helpers
        val ensureCreateJs = com.example.isolation.IsolatedAiPersonaEngine.buildEnsureTargetClickedAfterTouchJs(
            targetId = "pv_h_10",
            actionTag = "CLICKED_CREATE"
        )
        assertTrue(ensureCreateJs.contains("CLICKED_CREATE"))
        assertTrue(ensureCreateJs.contains("onRegNow"))

        val ensureTryAgainJs = com.example.isolation.IsolatedAiPersonaEngine.buildEnsureTargetClickedAfterTouchJs(
            targetId = "pv_h_11",
            actionTag = "INCORRECT_PWD_TRY_AGAIN"
        )
        assertTrue(ensureTryAgainJs.contains("INCORRECT_PWD_TRY_AGAIN"))
        assertTrue(ensureTryAgainJs.contains("smartClick(el)"))

        // Verify HumanFormStepPlan parses INCORRECT_PWD_TRY_AGAIN and REFRESH_FOR_OTP cleanly
        val tryAgainPlan = com.example.isolation.IsolatedAiPersonaEngine.parseHumanFormStepPlan(
            "\"{\\\"action\\\":\\\"HUMAN_TAP_AND_ADVANCE\\\",\\\"stage\\\":\\\"OTP\\\",\\\"detail\\\":\\\"Try again\\\",\\\"targetId\\\":\\\"pv_h_11\\\",\\\"fieldLabel\\\":\\\"INCORRECT_PWD_TRY_AGAIN\\\",\\\"tapXNorm\\\":0.5,\\\"tapYNorm\\\":0.6}\""
        )
        assertNotNull(tryAgainPlan)
        assertEquals("INCORRECT_PWD_TRY_AGAIN", tryAgainPlan!!.fieldLabel)
        assertEquals("OTP", tryAgainPlan.stage)

        val refreshPlan = com.example.isolation.IsolatedAiPersonaEngine.parseHumanFormStepPlan(
            "\"{\\\"action\\\":\\\"REFRESH_FOR_OTP\\\",\\\"stage\\\":\\\"OTP\\\",\\\"detail\\\":\\\"Refresh for OTP\\\"}\""
        )
        assertNotNull(refreshPlan)
        assertEquals("REFRESH_FOR_OTP", refreshPlan!!.action)
        assertEquals("OTP", refreshPlan.stage)
    }

    @Test
    fun `ai persona engine clicks get started and blocks find my account recovery targets`() {
        val persona = com.example.isolation.IsolatedAiPersonaEngine.generateLocalFallbackPersona(
            emailOverride = "splash_test@vookmail.com"
        )
        val inspectJs = com.example.isolation.IsolatedAiPersonaEngine.buildInspectNextHumanStepJs(persona)
        val autoJs = com.example.isolation.IsolatedAiPersonaEngine.buildAutoStepJs(persona)

        assertTrue(inspectJs.contains("isBlockedAccountRecoveryTarget"))
        assertTrue(inspectJs.contains("find my account|find your account"))
        assertTrue(inspectJs.contains("CLICKED_GET_STARTED"))
        assertTrue(inspectJs.contains("isJoinSplashScreen"))
        assertTrue(inspectJs.contains("isSplashButtonActiveAndVisible"))
        assertTrue(inspectJs.contains("hasExplicitRegSignal"))
        assertTrue(inspectJs.contains("hasRegUiControls"))
        assertTrue(inspectJs.contains("aria-hidden"))
        assertTrue(inspectJs.contains("BACK_FROM_FIND_ACCOUNT"))

        assertTrue(autoJs.contains("isBlockedAccountRecoveryTarget"))
        assertTrue(autoJs.contains("find my account|find your account"))
        assertTrue(autoJs.contains("CLICKED_GET_STARTED"))
        assertTrue(autoJs.contains("isJoinSplashScreen"))
        assertTrue(autoJs.contains("isSplashButtonActiveAndVisible"))
        assertTrue(autoJs.contains("hasExplicitRegSignal"))
        assertTrue(autoJs.contains("hasRegUiControls"))
        assertTrue(autoJs.contains("BACK_FROM_FIND_ACCOUNT"))

        val ensureGetStartedJs = com.example.isolation.IsolatedAiPersonaEngine.buildEnsureTargetClickedAfterTouchJs(
            targetId = "pv_h_12",
            actionTag = "CLICKED_GET_STARTED"
        )
        assertTrue(ensureGetStartedJs.contains("CLICKED_GET_STARTED"))
        assertTrue(ensureGetStartedJs.contains("onNextRegForm"))
        assertTrue(ensureGetStartedJs.contains("isSplashButtonActiveAndVisible"))

        val verifySafeTapJs = com.example.isolation.IsolatedAiPersonaEngine.buildVerifySafeTapCoordsJs(
            targetId = "pv_h_12",
            xNorm = 0.5f,
            yNorm = 0.8f
        )
        assertTrue(verifySafeTapJs.contains("elementFromPoint"))
        assertTrue(verifySafeTapJs.contains("isBlockedRecoveryNode"))

        val clickByTextBlockedJs = com.example.isolation.IsolatedAiPersonaEngine.buildClickButtonByTextJs("Find my account")
        assertTrue(clickByTextBlockedJs.contains("isBlockedRecoveryNode"))
        assertTrue(clickByTextBlockedJs.contains("find my account|find your account"))

        val domMapJs = com.example.isolation.IsolatedTouchGestureExecutor.buildDomInteractiveMapJs()
        assertTrue(domMapJs.contains("find my account|find your account"))
        assertTrue(domMapJs.contains("\\/login\\/identify"))
        assertTrue(domMapJs.contains("aria-hidden"))
        assertTrue(domMapJs.contains("textarea"))
        assertTrue(domMapJs.contains("quay lại|trở lại|hủy"))
    }

    @Test
    fun `locale navigation guard and reg flow state prevent mid-form bounce back to get started`() {
        assertNull(com.example.isolation.ShieldInjectionEngine.shouldOverrideNavigationWithEnglishLocale("https://m.facebook.com/reg/"))
        assertNull(com.example.isolation.ShieldInjectionEngine.shouldOverrideNavigationWithEnglishLocale("https://m.facebook.com/nt/screen/?s=1"))
        val viRewritten = com.example.isolation.ShieldInjectionEngine.shouldOverrideNavigationWithEnglishLocale("https://m.facebook.com/reg/?locale=vi_VN")
        assertTrue(viRewritten != null && viRewritten.contains("locale=en_US"))

        assertFalse(
            com.example.isolation.IsolatedAiAutomationExecutor.shouldReloadRegOnFindAccountRecovery(
                currentUrl = "https://m.facebook.com/reg/",
                hasEnteredRegFlow = true
            )
        )
        assertTrue(
            com.example.isolation.IsolatedAiAutomationExecutor.shouldReloadRegOnFindAccountRecovery(
                currentUrl = "https://m.facebook.com/login/identify/",
                hasEnteredRegFlow = true
            )
        )

        val persona = com.example.isolation.IsolatedAiPersonaEngine.generateLocalFallbackPersona(
            emailOverride = "guard_check@vookmail.com"
        )
        val inspectJs = com.example.isolation.IsolatedAiPersonaEngine.buildInspectNextHumanStepJs(persona)
        val autoJs = com.example.isolation.IsolatedAiPersonaEngine.buildAutoStepJs(persona)
        listOf(inspectJs, autoJs).forEach { js ->
            assertTrue(js.contains("isSplashOnlyUi"))
            assertTrue(js.contains("isStandaloneFindAccountScreen"))
            assertTrue(js.contains("hasVisibleEmailInp"))
            assertTrue(js.contains("isBackOrDismissControl"))
            assertTrue(js.contains("resolveTargetElementByTidOrHint"))
            assertTrue(js.contains("HTMLTextAreaElement"))
            assertTrue(js.contains("hasUnfilledTextOrPassword"))
            assertFalse(js.contains("^(Next|Continue|Submit|Get started|Get Started"))
        }

        val focusJs = com.example.isolation.IsolatedAiPersonaEngine.buildFocusOrCheckTargetJs("pv_h_1", "Email")
        assertTrue(focusJs.contains("resolveTargetElementByTidOrHint"))
        assertTrue(focusJs.contains("tagName"))
        assertTrue(focusJs.contains("inputType"))

        val typeJs = com.example.isolation.IsolatedAiPersonaEngine.buildTypeSingleCharToTargetJs("pv_h_1", "ab", "b", "Email")
        assertTrue(typeJs.contains("resolveTargetElementByTidOrHint"))
        assertTrue(typeJs.contains("HTMLTextAreaElement"))

        val readJs = com.example.isolation.IsolatedAiPersonaEngine.buildReadTargetValueJs("pv_h_1", "Email")
        assertTrue(readJs.contains("resolveTargetElementByTidOrHint"))
        assertTrue(readJs.contains("el.value"))

        val selectJs = com.example.isolation.IsolatedAiPersonaEngine.buildSetSelectOrDateValueJs("pv_h_2", "1998-05-12", "Ngày sinh")
        assertTrue(selectJs.contains("resolveTargetElementByTidOrHint"))
    }

    @Test
    fun `anti282 spoof consistency gender selection and post otp completion scripts are present`() {
        val spoofScript = com.example.isolation.ShieldInjectionEngine.buildShieldSpoofScript(
            preset = com.example.model.UserAgentPreset.GALAXY_S25_ULTRA,
            blockWebRtcLeak = true,
            dnsShieldEnabled = true,
            fingerprintShieldEnabled = true,
            containerSalt = "anti_282_salt"
        )
        assertTrue(spoofScript.contains("availWidth"))
        assertTrue(spoofScript.contains("outerWidth"))
        assertTrue(spoofScript.contains("webdriver"))
        assertTrue(spoofScript.contains("AudioBuffer"))
        assertTrue(spoofScript.contains("window.chrome"))
        assertTrue(spoofScript.contains("getBattery"))
        assertTrue(spoofScript.contains("__cctx"))
        assertTrue(spoofScript.contains("doNotTrack"))

        val persona = com.example.isolation.IsolatedAiPersonaEngine.generateLocalFallbackPersona(
            emailOverride = "gender_and_282@vookmail.com",
            countryHint = "US"
        )
        val inspectJs = com.example.isolation.IsolatedAiPersonaEngine.buildInspectNextHumanStepJs(persona)
        val autoJs = com.example.isolation.IsolatedAiPersonaEngine.buildAutoStepJs(persona)
        listOf(inspectJs, autoJs).forEach { js ->
            assertTrue(js.contains("matchesTargetGenderText"))
            assertTrue(js.contains("resolveRadioTapContainer"))
            assertTrue(js.contains("hasGenderUiOnScreen"))
            assertTrue(js.contains("ACCOUNT_CREATED_SUCCESS"))
            assertTrue(js.contains("hasLoggedInUserCookie"))
            assertTrue(js.contains("Skip"))
        }
        assertTrue(inspectJs.contains("GENDER_SELECTED"))
        assertTrue(inspectJs.contains("PRONOUN_SELECTED"))
    }

    @Test
    fun `firebase gemini free form agent parses step plans and builds safe dom snapshot scripts`() {
        val typePlanJson = """
            {
              "actionType": "TYPE_VALUE",
              "targetId": "pvg_1_12345",
              "personaField": "FIRST_NAME",
              "literalValue": "",
              "buttonText": "",
              "tapXNorm": 0.48,
              "tapYNorm": 0.35,
              "reasoning": "Điền First name từ persona"
            }
        """.trimIndent()
        val typePlan = com.example.data.ai.FirebaseGeminiFormAgent.parseGeminiFormStepPlan(typePlanJson)
        assertEquals("TYPE_VALUE", typePlan.actionType)
        assertEquals("pvg_1_12345", typePlan.targetId)
        assertEquals("FIRST_NAME", typePlan.personaField)
        assertEquals(0.48f, typePlan.tapXNorm, 0.001f)

        val clickPlanJson = """
            {
              "actionType": "CLICK_BUTTON",
              "targetId": "pvg_4_99999",
              "personaField": "NONE",
              "buttonText": "Next",
              "tapXNorm": 0.50,
              "tapYNorm": 0.72,
              "reasoning": "Bấm Next để qua bước tiếp theo"
            }
        """.trimIndent()
        val clickPlan = com.example.data.ai.FirebaseGeminiFormAgent.parseGeminiFormStepPlan(clickPlanJson)
        assertEquals("CLICK_BUTTON", clickPlan.actionType)
        assertEquals("Next", clickPlan.buttonText)

        val snapshotJs = com.example.data.ai.FirebaseGeminiFormAgent.buildDomFormSnapshotJs()
        assertTrue(snapshotJs.contains("data-pv-gemini-id"))
        assertTrue(snapshotJs.contains("find my account|find your account"))
        assertTrue(snapshotJs.contains("quay lại|trở lại|hủy"))

        val resolveJs = com.example.data.ai.FirebaseGeminiFormAgent.buildFocusOrResolveGeminiElementJs("pvg_1_12345")
        assertTrue(resolveJs.contains("data-pv-human-target"))
        assertTrue(resolveJs.contains("pvg_1_12345"))

        val nextClickJs = com.example.isolation.IsolatedAiPersonaEngine.buildEnsureTargetClickedAfterTouchJs("pv_h_next", "FILLED_AND_NEXT")
        assertTrue(nextClickJs.contains("FILLED_AND_NEXT"))
        assertTrue(nextClickJs.contains("NEXT_STEP"))
    }

    @Test
    fun `real device webview hardening strips wv configures settings and aligns date prototype timezone`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val webView = android.webkit.WebView(context)
        val geoProfile = com.example.isolation.GeoLocaleSyncEngine.resolveGeoProfile(
            configuredCountryCode = "JP",
            vpnCountryShort = "JP",
            vpnCountryLong = "Japan",
            containerSalt = "webview_hardening_test"
        )

        com.example.isolation.ShieldInjectionEngine.configureRealDeviceWebView(
            webView = webView,
            preset = com.example.model.UserAgentPreset.GALAXY_S26_ULTRA,
            blockWebRtcLeak = true,
            dnsShieldEnabled = true,
            fingerprintShieldEnabled = true,
            containerSalt = "webview_hardening_test",
            geoProfile = geoProfile,
            forceEnglishLanguage = true,
            vpnIp = "219.100.37.15"
        )

        val appliedUa = webView.settings.userAgentString
        assertTrue(appliedUa.contains("SM-S948B"))
        assertFalse(appliedUa.contains("; wv"))
        assertFalse(webView.settings.allowFileAccess)
        assertTrue(webView.settings.domStorageEnabled)
        assertTrue(webView.settings.javaScriptEnabled)

        val spoofScript = com.example.isolation.ShieldInjectionEngine.buildShieldSpoofScript(
            preset = com.example.model.UserAgentPreset.GALAXY_S26_ULTRA,
            blockWebRtcLeak = true,
            dnsShieldEnabled = true,
            fingerprintShieldEnabled = true,
            containerSalt = "webview_hardening_test",
            geoProfile = geoProfile,
            forceEnglishLanguage = true,
            vpnIp = "219.100.37.15"
        )
        assertTrue(spoofScript.contains("Date.prototype.toTimeString"))
        assertTrue(spoofScript.contains("Date.prototype.toDateString"))
        assertTrue(spoofScript.contains("Date.prototype.getHours"))
        assertTrue(spoofScript.contains("__pvCustomTzSet"))
        assertTrue(spoofScript.contains("portrait-primary"))
    }

    @Test
    fun `vookmail extraction script ignores getnada and parses verified email cleanly`() {
        val extractJs = com.example.isolation.IsolatedTempMailClient.buildExtractTempMailJs()
        assertFalse(extractJs.contains("getnada"))
        assertTrue(extractJs.contains("vookmail@vookmail.com"))

        val parsed = com.example.isolation.IsolatedTempMailClient.parseExtractVookMailResult(
            """{"email":"alex.carter99@vookmail.com","text":"Inbox"}"""
        )
        assertEquals("alex.carter99@vookmail.com", parsed.first)
    }

    @Test
    fun `humanized typing finish and post touch click scripts avoid synthetic bursts`() {
        val typeJs = com.example.isolation.IsolatedAiPersonaEngine.buildTypeSingleCharToTargetJs(
            targetId = "pv_1",
            fullValueSoFar = "ab",
            charStr = "b",
            fieldLabel = "Tên"
        )
        assertTrue(typeJs.contains("setTimeout"))
        assertTrue(typeJs.contains("KeyboardEvent('keyup'"))
        assertFalse(typeJs.contains("TouchEvent"))

        val finishJs = com.example.isolation.IsolatedAiPersonaEngine.buildFinishFieldTypingJs("pv_1", "Tên")
        val finishBody = finishJs.substringAfter("var el = resolveTargetElementByTidOrHint")
        assertTrue(finishBody.contains("new Event('change'"))
        assertFalse(finishBody.contains("blur"))

        val ensureJs = com.example.isolation.IsolatedAiPersonaEngine.buildEnsureTargetClickedAfterTouchJs("pv_1", "FILLED_AND_NEXT")
        assertTrue(ensureJs.contains("aria-busy"))
        assertTrue(ensureJs.contains("next|continue|tiếp|tiếp tục"))
    }

    @Test
    fun `mlkit strict six digit captcha extractor and autofill routing never invoke ai agent`() {
        assertEquals(
            "482913",
            com.example.isolation.MlKitCaptchaSolver.extractStrictSixDigitCandidate(
                recognizedLines = listOf("Enter the numbers", "482913"),
                hasCroppedBox = false,
                pageTextHint = "Enter the numbers you see"
            )
        )
        assertEquals(
            "482913",
            com.example.isolation.MlKitCaptchaSolver.extractStrictSixDigitCandidate(
                recognizedLines = listOf("4 8 2 9 1 3"),
                hasCroppedBox = true
            )
        )
        assertEquals(
            "482913",
            com.example.isolation.MlKitCaptchaSolver.extractStrictSixDigitCandidate(
                recognizedLines = listOf("482-913"),
                hasCroppedBox = true
            )
        )
        assertEquals(
            "482913",
            com.example.isolation.MlKitCaptchaSolver.extractStrictSixDigitCandidate(
                recognizedLines = listOf("4B29I3"),
                hasCroppedBox = true,
                pageTextHint = "enter the numbers"
            )
        )
        assertEquals(
            "482913",
            com.example.isolation.MlKitCaptchaSolver.extractStrictSixDigitCandidate(
                recognizedLines = listOf("48", "29", "13"),
                hasCroppedBox = true
            )
        )
        assertNull(
            com.example.isolation.MlKitCaptchaSolver.extractStrictSixDigitCandidate(
                recognizedLines = listOf("2025", "hello"),
                hasCroppedBox = false,
                pageTextHint = "enter the numbers"
            )
        )

        val dummySrc = android.graphics.Bitmap.createBitmap(120, 48, android.graphics.Bitmap.Config.ARGB_8888)
        dummySrc.eraseColor(android.graphics.Color.WHITE)
        val adaptiveVariants = com.example.isolation.MlKitCaptchaSolver.buildAdaptiveDigitOcrVariants(dummySrc)
        assertEquals(2, adaptiveVariants.size)
        assertTrue(adaptiveVariants.all { !it.isRecycled && it.width >= 420 })
        adaptiveVariants.forEach { it.recycle() }
        dummySrc.recycle()

        val persona = com.example.isolation.IsolatedAiPersonaEngine.generateLocalFallbackPersona(
            emailOverride = "captcha6@vookmail.com"
        )
        val captchaDisabledAgent = com.example.isolation.CustomAiAgentConfig(
            agentId = "no_captcha_agent",
            canAutoFillPersona = true,
            canSolveCaptcha = false
        )
        val inspectJs = com.example.isolation.IsolatedAiPersonaEngine.buildInspectNextHumanStepJs(
            persona = persona,
            agentConfig = captchaDisabledAgent
        )
        val autoJs = com.example.isolation.IsolatedAiPersonaEngine.buildAutoStepJs(
            persona = persona,
            agentConfig = captchaDisabledAgent
        )
        assertTrue(inspectJs.contains("'MLKIT_AUTOFILL_CAPTCHA'"))
        assertTrue(autoJs.contains("action:'MLKIT_AUTOFILL_CAPTCHA'"))
        // Text/6-digit CAPTCHA branch appears before slider/grid ALLOW_CAPTCHA check
        assertTrue(inspectJs.indexOf("MLKIT_AUTOFILL_CAPTCHA") in 1 until inspectJs.indexOf("hasSliderOrPuzzleCaptcha"))
        assertTrue(autoJs.indexOf("MLKIT_AUTOFILL_CAPTCHA") in 1 until autoJs.indexOf("hasSliderOrPuzzleCaptcha"))

        val locateJs = com.example.isolation.IsolatedAiPersonaEngine.buildLocateCaptchaTargetAndSubmitJs()
        assertTrue(locateJs.contains("data-pv-human-target"))
        assertTrue(locateJs.contains("submitTargetId"))

        val refreshJs = com.example.isolation.IsolatedAiPersonaEngine.buildClickRefreshCaptchaJs()
        assertTrue(refreshJs.contains("try another"))
        assertTrue(refreshJs.contains("smartClick"))

        assertTrue(
            com.example.isolation.IsolatedAiAutomationExecutor.isEnteredRegFlowSignal(
                rawAction = "MLKIT_AUTOFILL_CAPTCHA",
                planTag = "",
                currentUrl = "https://m.facebook.com/reg/"
            )
        )
    }

    @Test
    fun `hear this code audio captcha solver parses audio hooks normalizes spoken digits and detects mime`() {
        assertEquals(
            "482913",
            com.example.isolation.AudioCaptchaSolver.normalizeSpokenCaptchaCode(
                rawCode = "",
                spokenTranscript = "The code is four, eight, two, nine, one, three. Once again, 4 8 2 9 1 3."
            )
        )
        assertEquals(
            "057192",
            com.example.isolation.AudioCaptchaSolver.normalizeSpokenCaptchaCode(
                rawCode = "",
                spokenTranscript = "zero five seven one nine two",
                expectNumericOnly = true
            )
        )
        assertEquals(
            "391406",
            com.example.isolation.AudioCaptchaSolver.normalizeSpokenCaptchaCode(
                rawCode = "391406",
                spokenTranscript = "3 9 1 4 0 6"
            )
        )
        assertEquals(
            "740281",
            com.example.isolation.AudioCaptchaSolver.normalizeSpokenCaptchaCode(
                rawCode = "",
                spokenTranscript = "bảy bốn không hai tám một",
                expectNumericOnly = true
            )
        )
        assertEquals(
            "audio/wav",
            com.example.isolation.AudioCaptchaSolver.detectAudioMimeType(
                rawMime = "",
                urlHint = "",
                bytes = byteArrayOf('R'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(), 'F'.code.toByte(), 0, 0, 0, 0, 'W'.code.toByte(), 'A'.code.toByte(), 'V'.code.toByte(), 'E'.code.toByte())
            )
        )
        assertEquals(
            "audio/mpeg",
            com.example.isolation.AudioCaptchaSolver.detectAudioMimeType(
                rawMime = "",
                urlHint = "https://m.facebook.com/captcha/tfbimageaudio?id=1",
                bytes = byteArrayOf('I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), 3, 0, 0, 0, 0, 0, 0, 0, 0)
            )
        )

        val hearParsed = com.example.isolation.AudioCaptchaSolver.parseHearButtonLocation(
            """{"found":true,"targetId":"pv_h_2","tapXNorm":0.42,"tapYNorm":0.61,"label":"Hear this code","hasAudioElement":false}"""
        )
        assertNotNull(hearParsed)
        assertTrue(hearParsed!!.found)
        assertEquals("Hear this code", hearParsed.label)
        assertEquals(0.42f, hearParsed.tapXNorm, 0.001f)

        val payload = com.example.isolation.AudioCaptchaSolver.parseCapturedAudioPayload(
            """{"ready":true,"hasData":true,"url":"blob:https://m.facebook.com/123","mimeType":"audio/mpeg","b64Data":"AAAA","captureCount":1}"""
        )
        assertNotNull(payload)
        assertTrue(payload!!.ready)
        assertTrue(payload.hasData)
        assertEquals("audio/mpeg", payload.mimeType)

        val hookJs = com.example.isolation.IsolatedAiPersonaEngine.buildInstallAudioCaptchaHookJs()
        assertTrue(hookJs.contains("__pvAudioCaptures"))
        assertTrue(hookJs.contains("HTMLMediaElement.prototype.play"))
        assertTrue(hookJs.contains("URL.createObjectURL"))

        val locateHearJs = com.example.isolation.IsolatedAiPersonaEngine.buildLocateAndClickHearThisCodeJs()
        assertTrue(locateHearJs.contains("hear this code"))
        assertTrue(locateHearJs.contains("nghe mã này"))

        val readAudioJs = com.example.isolation.IsolatedAiPersonaEngine.buildReadCapturedCaptchaAudioJs()
        assertTrue(readAudioJs.contains("__pvCaptureAudioUrl"))
        assertTrue(readAudioJs.contains("b64Data"))
    }

    @Test
    fun `local latin transliteration and age over 40 rules work across regions`() {
        assertEquals(
            "Nguyen Van Hung",
            com.example.isolation.IsolatedAiPersonaEngine.transliterateToLatinName("Nguyễn Văn Hùng")
        )
        assertEquals(
            "Lukasz Zolc Muller",
            com.example.isolation.IsolatedAiPersonaEngine.transliterateToLatinName("Łukasz Żółć-Müller")
        )
        assertEquals(
            "",
            com.example.isolation.IsolatedAiPersonaEngine.transliterateToLatinName("佐藤 陽翔")
        )

        val clampedYoungYear = com.example.isolation.IsolatedAiPersonaEngine.enforceBirthYearOver40(1998, 2026)
        assertTrue(clampedYoungYear in 1962..1984)
        assertEquals(1975, com.example.isolation.IsolatedAiPersonaEngine.enforceBirthYearOver40(1975, 2026))

        val asciiNameRegex = Regex("^[A-Za-z ]+$")
        val regions = listOf("VN", "JP", "KR", "TH", "TW", "DE", "FR", "BR", "US", "")
        val currentYear = com.example.isolation.IsolatedAiPersonaEngine.currentCalendarYear()
        for (region in regions) {
            repeat(5) {
                val persona = com.example.isolation.IsolatedAiPersonaEngine.generateLocalFallbackPersona(
                    countryHint = region
                )
                assertTrue("Expected age > 40 for $region, dobYear=${persona.dobYear}", persona.dobYear <= currentYear - 42)
                assertTrue("Expected pure ASCII fullName for $region: ${persona.fullName}", asciiNameRegex.matches(persona.fullName))
                assertTrue("Expected pure ASCII firstName for $region: ${persona.firstName}", asciiNameRegex.matches(persona.firstName))
                assertTrue("Expected pure ASCII lastName for $region: ${persona.lastName}", asciiNameRegex.matches(persona.lastName))
                assertTrue("Expected >= 2 words in fullName for $region: ${persona.fullName}", persona.fullName.trim().split(Regex("\\s+")).size >= 2)
            }
        }
    }

    @Test
    fun `background silent audio captcha hooks detection parser and 6-digit normalization work`() {
        val hookJs = com.example.isolation.IsolatedAiPersonaEngine.buildInstallAudioCaptchaHookJs()
        assertTrue(hookJs.contains("__pvSilentCaptchaAudio"))
        assertTrue(hookJs.contains("decodeAudioData"))
        assertTrue(hookJs.contains("HTMLMediaElement.prototype.load"))

        val muteJs = com.example.isolation.IsolatedAiPersonaEngine.buildSetSilentCaptchaAudioJs(true)
        assertTrue(muteJs.contains("window.__pvSilentCaptchaAudio = true"))
        assertTrue(muteJs.contains("el.muted = true"))

        val unmuteJs = com.example.isolation.IsolatedAiPersonaEngine.buildSetSilentCaptchaAudioJs(false)
        assertTrue(unmuteJs.contains("window.__pvSilentCaptchaAudio = false"))

        val detectJs = com.example.isolation.IsolatedAiPersonaEngine.buildDetectBackgroundAudioCaptchaReadyJs()
        assertTrue(detectJs.contains("expectSixDigits"))
        assertTrue(detectJs.contains("hasHearControl"))

        val detParsed = com.example.isolation.AudioCaptchaSolver.parseBackgroundCaptchaDetection(
            """{"ready":true,"hasHearControl":true,"hasAudioElement":false,"expectSixDigits":true,"signature":"/checkpoint|captcha|hear||"}"""
        )
        assertNotNull(detParsed)
        assertTrue(detParsed!!.ready)
        assertTrue(detParsed.hasHearControl)
        assertTrue(detParsed.expectSixDigits)
        assertEquals("/checkpoint|captcha|hear||", detParsed.signature)

        assertEquals(
            "448889",
            com.example.isolation.AudioCaptchaSolver.normalizeSpokenCaptchaCode(
                rawCode = "",
                spokenTranscript = "double four triple eight niner",
                expectNumericOnly = true
            )
        )
        assertEquals(
            "015792",
            com.example.isolation.AudioCaptchaSolver.normalizeSpokenCaptchaCode(
                rawCode = "",
                spokenTranscript = "linh mốt nhăm bảy chín hai",
                expectNumericOnly = true
            )
        )
        assertEquals(
            "482913",
            com.example.isolation.AudioCaptchaSolver.normalizeSpokenCaptchaCode(
                rawCode = "482913482913",
                spokenTranscript = "",
                expectNumericOnly = true
            )
        )
        assertEquals(
            "051289",
            com.example.isolation.AudioCaptchaSolver.normalizeSpokenCaptchaCode(
                rawCode = "O5I2B9",
                spokenTranscript = "",
                expectNumericOnly = true
            )
        )

        // In-place audio interception prevents jumping away from the CAPTCHA screen to a media player
        assertTrue(
            com.example.isolation.AudioCaptchaSolver.isAudioCaptchaNavigationUrl(
                "https://m.facebook.com/captcha/tfbimageaudio?id=abc123"
            )
        )
        assertTrue(
            com.example.isolation.AudioCaptchaSolver.isAudioCaptchaNavigationUrl(
                "https://cdn.example.com/challenge/code.mp3?token=1"
            )
        )
        assertTrue(
            com.example.isolation.AudioCaptchaSolver.isAudioCaptchaNavigationUrl(
                "data:audio/mpeg;base64,SUQz"
            )
        )
        assertFalse(
            com.example.isolation.AudioCaptchaSolver.isAudioCaptchaNavigationUrl(
                "https://m.facebook.com/checkpoint/828281030927956/"
            )
        )
        assertFalse(
            com.example.isolation.AudioCaptchaSolver.isAudioCaptchaNavigationUrl(
                "https://m.facebook.com/reg/"
            )
        )
        assertTrue(hookJs.contains("__pvAndroidAudioBridge"))
        assertTrue(hookJs.contains("e.preventDefault()"))
        assertTrue(hookJs.contains("window.open"))
    }
}

