package com.example.isolation

import android.content.Context
import android.graphics.Bitmap
import android.util.Base64
import android.util.Log
import com.example.data.ai.AutoFillPolicyHelper
import com.example.data.ai.FirebaseGeminiFormAgent
import com.example.data.ai.GroqAgentConfig
import com.example.data.ai.GroqDiagnosticClient
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

private const val TAG = "IsolatedAiPersonaEngine"
private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")

data class IsolatedAiPersona(
    val fullName: String,
    val firstName: String,
    val lastName: String,
    val dobMonth: Int,
    val dobDay: Int,
    val dobYear: Int,
    val gender: String,
    val email: String,
    val password: String,
    val twoFactorSecret: String,
    val uid: String = ""
) {
    val dobFormatted: String
        get() = String.format(Locale.US, "%02d/%02d/%04d", dobMonth, dobDay, dobYear)
}

data class CustomAiAgentConfig(
    val agentId: String = "",
    val agentName: String = "",
    val provider: String = "",
    val endpointUrl: String = "",
    val apiKey: String = "",
    val modelName: String = "",
    val systemPrompt: String = "",
    val canAutoFillPersona: Boolean = true,
    val canAutoFillOtp: Boolean = true,
    val canSolveCaptcha: Boolean = true,
    val canHandleCheckpoint282: Boolean = true,
    val canAutoTapAndDrag: Boolean = true,
    val autoStepDelayMs: Long = 1800L,
    val autoSubmitForms: Boolean = true,
    val customBirthdayDdMmYyyy: String = "",
    val maxVisionRetries: Int = 6,
    val isActive: Boolean = true,
    val isAutoFillAssigned: Boolean = false
) {
    fun isGeminiFree(): Boolean {
        return GroqAgentConfig.isGeminiFreeProviderOrEndpoint(
            provider = provider.ifBlank { agentName },
            endpointUrl = endpointUrl
        )
    }

    fun resolveEndpointAndKey(): Pair<String, String>? {
        if (isGeminiFree()) return null
        val providerHint = provider.ifBlank { agentName }
        val resolvedEndpoint = GroqAgentConfig.resolveEffectiveEndpoint(providerHint, endpointUrl)
        val resolvedKey = GroqAgentConfig.resolveAgentApiKey(providerHint, resolvedEndpoint, apiKey)
        if (resolvedEndpoint.isNotBlank() && resolvedKey.isNotBlank()) {
            return resolvedEndpoint to resolvedKey
        }
        val envGroq = GroqAgentConfig.readBuildConfigGroqKey()
        val isGroqOrDefault = providerHint.isBlank() || GroqAgentConfig.isGroqProviderOrEndpoint(providerHint, endpointUrl)
        if (envGroq.isNotBlank() && isGroqOrDefault) {
            return GroqAgentConfig.GROQ_CHAT_COMPLETIONS_ENDPOINT to envGroq
        }
        val envNvidia = GroqAgentConfig.readBuildConfigNvidiaKey()
        val isNvidiaOrDefault = providerHint.isBlank() || GroqAgentConfig.isNvidiaProviderOrEndpoint(providerHint, endpointUrl)
        if (envNvidia.isNotBlank() && isNvidiaOrDefault) {
            return GroqAgentConfig.NVIDIA_CHAT_COMPLETIONS_ENDPOINT to envNvidia
        }
        return null
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("agentId", agentId)
        put("agentName", agentName)
        put("provider", provider)
        put("endpointUrl", endpointUrl)
        put("apiKey", apiKey)
        put("modelName", modelName)
        put("systemPrompt", systemPrompt)
        put("canAutoFillPersona", canAutoFillPersona)
        put("canAutoFillOtp", canAutoFillOtp)
        put("canSolveCaptcha", canSolveCaptcha)
        put("canHandleCheckpoint282", canHandleCheckpoint282)
        put("canAutoTapAndDrag", canAutoTapAndDrag)
        put("autoStepDelayMs", autoStepDelayMs)
        put("autoSubmitForms", autoSubmitForms)
        put("customBirthdayDdMmYyyy", customBirthdayDdMmYyyy)
        put("maxVisionRetries", maxVisionRetries)
        put("isActive", isActive)
        put("isAutoFillAssigned", isAutoFillAssigned)
    }

    companion object {
        fun fromJson(obj: JSONObject): CustomAiAgentConfig = CustomAiAgentConfig(
            agentId = obj.optString("agentId"),
            agentName = obj.optString("agentName"),
            provider = obj.optString("provider"),
            endpointUrl = obj.optString("endpointUrl"),
            apiKey = obj.optString("apiKey"),
            modelName = obj.optString("modelName"),
            systemPrompt = obj.optString("systemPrompt"),
            canAutoFillPersona = obj.optBoolean("canAutoFillPersona", true),
            canAutoFillOtp = obj.optBoolean("canAutoFillOtp", true),
            canSolveCaptcha = obj.optBoolean("canSolveCaptcha", true),
            canHandleCheckpoint282 = obj.optBoolean("canHandleCheckpoint282", true),
            canAutoTapAndDrag = obj.optBoolean("canAutoTapAndDrag", true),
            autoStepDelayMs = obj.optLong("autoStepDelayMs", 1800L).coerceIn(600L, 5000L),
            autoSubmitForms = obj.optBoolean("autoSubmitForms", true),
            customBirthdayDdMmYyyy = obj.optString("customBirthdayDdMmYyyy"),
            maxVisionRetries = obj.optInt("maxVisionRetries", 6).coerceIn(1, 15),
            isActive = obj.optBoolean("isActive", true),
            isAutoFillAssigned = obj.optBoolean("isAutoFillAssigned", false)
        )

        fun toPoolJson(configs: List<CustomAiAgentConfig>): String {
            val arr = JSONArray()
            configs.forEach { arr.put(it.toJson()) }
            return arr.toString()
        }

        fun fromPoolJson(raw: String?): List<CustomAiAgentConfig> {
            if (raw.isNullOrBlank()) return emptyList()
            return try {
                val arr = JSONArray(raw)
                buildList {
                    for (i in 0 until arr.length()) {
                        arr.optJSONObject(i)?.let { add(fromJson(it)) }
                    }
                }
            } catch (_: Exception) {
                emptyList()
            }
        }
    }
}

data class CaptchaVisionDecision(
    val screenType: String,
    val captchaText: String = "",
    val buttonToClick: String = "",
    val gridIndices: List<Int> = emptyList(),
    val tapXNorm: Float = -1f,
    val tapYNorm: Float = -1f,
    val dragStartXNorm: Float = -1f,
    val dragStartYNorm: Float = -1f,
    val dragEndXNorm: Float = -1f,
    val dragEndYNorm: Float = -1f,
    val reasoning: String = ""
)

object IsolatedAiPersonaEngine {

    private val httpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(28, TimeUnit.SECONDS)
            .build()
    }

    private data class LocalLatinNamePool(
        val maleGiven: List<String>,
        val femaleGiven: List<String>,
        val surnames: List<String>,
        val surnameFirst: Boolean = false
    )

    private val vnLatinPool = LocalLatinNamePool(
        maleGiven = listOf(
            "Duc Anh", "Hoang Nam", "Quang Huy", "Tuan Kiet", "Minh Quan", "Thanh Tung",
            "Gia Bao", "Van Hung", "Trung Hieu", "Anh Tuan", "Tien Dat", "Huu Phuoc",
            "Quoc Bao", "Thanh Long", "Ngoc Son", "Hai Dang"
        ),
        femaleGiven = listOf(
            "Minh Chau", "Thao Vy", "Khanh Linh", "Ngoc Han", "Phuong Thao", "Bao Ngoc",
            "Thu Ha", "Lan Anh", "Thanh Tam", "Kim Ngan", "Quynh Anh", "My Duyen",
            "Dieu Linh", "Huong Giang", "Tuyet Mai", "Nhu Quynh"
        ),
        surnames = listOf(
            "Nguyen", "Tran", "Le", "Pham", "Hoang", "Huynh", "Phan", "Vu",
            "Vo", "Dang", "Bui", "Do", "Ho", "Ngo", "Duong", "Ly"
        ),
        surnameFirst = true
    )

    private val jpLatinPool = LocalLatinNamePool(
        maleGiven = listOf(
            "Haruto", "Ren", "Sota", "Kaito", "Riku", "Takumi", "Kenji", "Hiroshi",
            "Koji", "Daichi", "Taro", "Kazuki", "Daisuke", "Shinji", "Masato", "Yuto"
        ),
        femaleGiven = listOf(
            "Yui", "Hina", "Sakura", "Mei", "Aoi", "Yuna", "Rina", "Keiko",
            "Haruka", "Misaki", "Yoko", "Naomi", "Ayaka", "Kumiko", "Akiko", "Nanami"
        ),
        surnames = listOf(
            "Sato", "Suzuki", "Takahashi", "Tanaka", "Watanabe", "Ito", "Yamamoto",
            "Nakamura", "Kobayashi", "Yoshida", "Yamada", "Sasaki", "Inoue", "Kimura"
        ),
        surnameFirst = false
    )

    private val krLatinPool = LocalLatinNamePool(
        maleGiven = listOf(
            "Minjun", "Jiwon", "Doyun", "Seojun", "Hyunwoo", "Jaesung", "Sunghoon",
            "Donghyun", "Taeho", "Junho", "Youngho", "Sanghoon", "Kyungmin", "Seokjin"
        ),
        femaleGiven = listOf(
            "Seoyeon", "Haeun", "Jisoo", "Minji", "Sujin", "Eunji", "Jiwoo",
            "Hyejin", "Yuna", "Soojung", "Soyoung", "Younghee", "Mina", "Eunyoung"
        ),
        surnames = listOf(
            "Kim", "Lee", "Park", "Choi", "Jung", "Kang", "Cho", "Yoon",
            "Jang", "Lim", "Han", "Shin", "Seo", "Kwon"
        ),
        surnameFirst = false
    )

    private val cnTwHkLatinPool = LocalLatinNamePool(
        maleGiven = listOf(
            "Wei", "Zhiwei", "Jianyu", "Haoran", "Ming", "Jun", "Wenhao",
            "Cheng", "Zhiming", "Guoliang", "Yong", "Jianhua", "Kaiming", "Jiahao"
        ),
        femaleGiven = listOf(
            "Yuting", "Meiling", "Jiaqi", "Shuifen", "Xinyi", "Ying", "Lihua",
            "Peishan", "Huimin", "Xiaoling", "Jingyi", "Fang", "Tingting", "Yue"
        ),
        surnames = listOf(
            "Chen", "Lin", "Wang", "Zhang", "Li", "Liu", "Huang", "Wu",
            "Zhou", "Xu", "Sun", "Ma", "Yang", "Zhao"
        ),
        surnameFirst = false
    )

    private val sgLatinPool = LocalLatinNamePool(
        maleGiven = listOf(
            "Wei Ming", "Ethan", "Zhi Hao", "Jun Jie", "Benjamin", "Daniel",
            "Kian Wee", "Boon Kiat", "Marcus", "Kenneth", "Desmond", "Kelvin"
        ),
        femaleGiven = listOf(
            "Hui Ling", "Rachel", "Chloe", "Siti Nur", "Mei Fang", "Clarice",
            "Shu Ting", "Vanessa", "Sharon", "Joanne", "Xin Yi", "Grace"
        ),
        surnames = listOf(
            "Tan", "Lim", "Lee", "Ng", "Ong", "Wong", "Goh", "Chua", "Koh", "Teo"
        ),
        surnameFirst = false
    )

    private val thLatinPool = LocalLatinNamePool(
        maleGiven = listOf(
            "Somchai", "Nattapong", "Kittipong", "Anucha", "Prasert", "Pongsakorn",
            "Chaiwat", "Sompop", "Wichai", "Thanaporn", "Surachai", "Boonchu"
        ),
        femaleGiven = listOf(
            "Suda", "Kannika", "Pimchanok", "Narumon", "Siriporn", "Wannapa",
            "Malee", "Chutima", "Supaporn", "Rattana", "Orathai", "Nittaya"
        ),
        surnames = listOf(
            "Srisai", "Chaiyaporn", "Wongsawat", "Rattanaporn", "Sukhum",
            "Thongchai", "Kittisak", "Boonmee", "Charoen", "Phromma"
        ),
        surnameFirst = false
    )

    private val idMyLatinPool = LocalLatinNamePool(
        maleGiven = listOf(
            "Budi", "Agus", "Rizky", "Ahmad", "Hendra", "Eko", "Dedi", "Andi",
            "Fajar", "Aiman", "Hafiz", "Farhan"
        ),
        femaleGiven = listOf(
            "Dewi", "Sari", "Nurul", "Aisyah", "Rina", "Putri", "Siti", "Indah",
            "Lestari", "Maya", "Farah", "Nadia"
        ),
        surnames = listOf(
            "Santoso", "Pratama", "Wijaya", "Kusuma", "Saputra", "Hakim",
            "Rahman", "Hidayat", "Susanto", "Siregar", "Abdullah", "Ibrahim"
        ),
        surnameFirst = false
    )

    private val phLatinPool = LocalLatinNamePool(
        maleGiven = listOf(
            "Mark", "Carlo", "Rafael", "Angelo", "Gabriel", "Miguel", "Jose", "Jerome"
        ),
        femaleGiven = listOf(
            "Maria", "Camille", "Angela", "Bianca", "Patricia", "Andrea", "Clarissa", "Teresa"
        ),
        surnames = listOf(
            "Santos", "Reyes", "Cruz", "Bautista", "Ocampo", "Garcia", "Mendoza", "Torres"
        ),
        surnameFirst = false
    )

    private val inLatinPool = LocalLatinNamePool(
        maleGiven = listOf(
            "Rajesh", "Vikram", "Arjun", "Sanjay", "Rohan", "Anil", "Suresh", "Amit"
        ),
        femaleGiven = listOf(
            "Priya", "Ananya", "Sunita", "Kavita", "Meera", "Deepa", "Neha", "Rekha"
        ),
        surnames = listOf(
            "Sharma", "Patel", "Verma", "Gupta", "Singh", "Kumar", "Nair", "Reddy"
        ),
        surnameFirst = false
    )

    private val deLatinPool = LocalLatinNamePool(
        maleGiven = listOf(
            "Lukas", "Stefan", "Markus", "Tobias", "Andreas", "Matthias", "Thomas", "Christian"
        ),
        femaleGiven = listOf(
            "Katrin", "Sabine", "Julia", "Hannah", "Claudia", "Petra", "Anna", "Susanne"
        ),
        surnames = listOf(
            "Weber", "Mueller", "Schmidt", "Schneider", "Fischer", "Wagner", "Becker", "Hoffmann"
        ),
        surnameFirst = false
    )

    private val frLatinPool = LocalLatinNamePool(
        maleGiven = listOf(
            "Julien", "Nicolas", "Pierre", "Laurent", "Olivier", "Christophe", "Sebastien", "Marc"
        ),
        femaleGiven = listOf(
            "Camille", "Claire", "Sophie", "Marion", "Nathalie", "Sandrine", "Celine", "Isabelle"
        ),
        surnames = listOf(
            "Bernard", "Thomas", "Petit", "Robert", "Richard", "Durand", "Moreau", "Lefevre"
        ),
        surnameFirst = false
    )

    private val esBrLatinPool = LocalLatinNamePool(
        maleGiven = listOf(
            "Carlos", "Mateo", "Alejandro", "Rafael", "Lucas", "Gabriel", "Fernando", "Diego"
        ),
        femaleGiven = listOf(
            "Lucia", "Sofia", "Camila", "Beatriz", "Carmen", "Elena", "Patricia", "Mariana"
        ),
        surnames = listOf(
            "Garcia", "Martinez", "Silva", "Santos", "Oliveira", "Pereira", "Rodriguez", "Lopez"
        ),
        surnameFirst = false
    )

    private val slavicLatinPool = LocalLatinNamePool(
        maleGiven = listOf(
            "Alexei", "Dmitry", "Sergei", "Ivan", "Andrei", "Marek", "Piotr", "Taras"
        ),
        femaleGiven = listOf(
            "Elena", "Natalia", "Olga", "Tatiana", "Irina", "Katarzyna", "Agnieszka", "Oksana"
        ),
        surnames = listOf(
            "Volkov", "Sokolov", "Morozov", "Kovalenko", "Nowak", "Kowalski", "Petrov", "Melnyk"
        ),
        surnameFirst = false
    )

    private val intlLatinPool = LocalLatinNamePool(
        maleGiven = listOf(
            "Robert", "Michael", "David", "Richard", "Thomas", "Charles", "Daniel", "Christopher",
            "Matthew", "Andrew", "Brian", "Kevin", "Steven", "Edward", "Mark", "Gregory"
        ),
        femaleGiven = listOf(
            "Jennifer", "Patricia", "Linda", "Elizabeth", "Susan", "Jessica", "Sarah", "Karen",
            "Nancy", "Margaret", "Sandra", "Michelle", "Laura", "Emily", "Hannah", "Rebecca"
        ),
        surnames = listOf(
            "Carter", "Brooks", "Bennett", "Reed", "Sullivan", "Turner", "Foster", "Morgan",
            "Parker", "Hayes", "Walker", "Mitchell", "collins".replaceFirstChar { it.uppercaseChar() }, "Anderson"
        ),
        surnameFirst = false
    )

    private val passwordWordBank = listOf(
        "amber", "brook", "cedar", "cloud", "coral", "delta", "ember", "flora",
        "frost", "grove", "haven", "ivory", "linen", "maple", "metro", "olive",
        "orbit", "pebble", "prism", "river", "rover", "sage", "spark", "stone",
        "summit", "terra", "timber", "velvet", "vivid", "willow"
    )

    private val passwordSymbols = listOf("!", "@", "#", "$", "_", "*")

    private fun generateNaturalPassword(): String {
        val w1 = passwordWordBank.random().replaceFirstChar { it.titlecase(Locale.US) }
        val w2 = passwordWordBank.random()
        val sym = passwordSymbols.random()
        val digits = (100..9999).random()
        return "$w1$sym$w2$digits"
    }

    internal fun currentCalendarYear(): Int {
        return runCatching {
            java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)
        }.getOrDefault(2026).coerceAtLeast(2026)
    }

    internal fun randomBirthYearOver40(currentYear: Int = currentCalendarYear()): Int {
        val minYear = currentYear - 64
        val maxYear = currentYear - 42
        return (minYear..maxYear).random()
    }

    internal fun enforceBirthYearOver40(
        rawYear: Int,
        currentYear: Int = currentCalendarYear()
    ): Int {
        val minAllowed = currentYear - 78
        val maxAllowed = currentYear - 41
        return if (rawYear in minAllowed..maxAllowed) {
            rawYear
        } else {
            randomBirthYearOver40(currentYear)
        }
    }

    internal fun transliterateToLatinName(raw: String): String {
        if (raw.isBlank()) return ""
        val mapped = buildString(raw.length + 8) {
            for (ch in raw) {
                when (ch) {
                    'đ' -> append('d')
                    'Đ' -> append('D')
                    'ß' -> append("ss")
                    'ø' -> append('o')
                    'Ø' -> append('O')
                    'ł' -> append('l')
                    'Ł' -> append('L')
                    'æ' -> append("ae")
                    'Æ' -> append("Ae")
                    'œ' -> append("oe")
                    'Œ' -> append("Oe")
                    else -> append(ch)
                }
            }
        }
        val decomposed = java.text.Normalizer.normalize(mapped, java.text.Normalizer.Form.NFD)
        val ascii = decomposed
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
            .replace(Regex("[^A-Za-z\\s-]"), " ")
            .replace("-", " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (ascii.isBlank()) return ""
        return ascii.split(" ")
            .filter { it.isNotBlank() }
            .joinToString(" ") { token ->
                token.lowercase(Locale.US).replaceFirstChar { it.titlecase(Locale.US) }
            }
    }

    private fun resolveLocalPool(countryHint: String): LocalLatinNamePool {
        val code = countryHint.trim().uppercase(Locale.US)
        return when {
            code == "VN" || code.contains("VIETNAM") -> vnLatinPool
            code == "JP" || code.contains("JAPAN") -> jpLatinPool
            code == "KR" || code.contains("KOREA") -> krLatinPool
            code in setOf("TW", "HK", "CN", "MO") || code.contains("TAIWAN") || code.contains("CHINA") || code.contains("HONG KONG") -> cnTwHkLatinPool
            code == "SG" || code.contains("SINGAPORE") -> sgLatinPool
            code == "TH" || code.contains("THAILAND") -> thLatinPool
            code in setOf("ID", "MY") || code.contains("INDONESIA") || code.contains("MALAYSIA") -> idMyLatinPool
            code == "PH" || code.contains("PHILIPPINES") -> phLatinPool
            code == "IN" || code.contains("INDIA") -> inLatinPool
            code in setOf("DE", "AT", "CH") || code.contains("GERMANY") -> deLatinPool
            code in setOf("FR", "BE") || code.contains("FRANCE") -> frLatinPool
            code in setOf("ES", "MX", "BR", "PT", "AR", "CO", "CL") || code.contains("SPAIN") || code.contains("BRAZIL") || code.contains("MEXICO") -> esBrLatinPool
            code in setOf("RU", "UA", "PL", "CZ", "BG") || code.contains("RUSSIA") || code.contains("UKRAINE") || code.contains("POLAND") -> slavicLatinPool
            code in setOf("US", "GB", "UK", "CA", "AU", "NZ", "IE", "NL") -> intlLatinPool
            else -> listOf(vnLatinPool, jpLatinPool, krLatinPool, sgLatinPool, thLatinPool, intlLatinPool).random()
        }
    }

    private data class GeneratedNameWithGender(
        val fullName: String,
        val firstName: String,
        val lastName: String,
        val gender: String
    )

    private infix fun Triple<String, String, String>.toGender(gender: String) =
        GeneratedNameWithGender(first, second, third, gender)

    private fun pickLocalLatinNameAndGender(countryHint: String): GeneratedNameWithGender {
        val pool = resolveLocalPool(countryHint)
        val isMale = (0..1).random() == 0
        val gender = if (isMale) "Male" else "Female"
        val given = transliterateToLatinName(
            (if (isMale) pool.maleGiven else pool.femaleGiven).random()
        )
        val surname = transliterateToLatinName(pool.surnames.random())
        return if (pool.surnameFirst) {
            // Vietnamese / Surname-first style: First = Given (e.g. "Duc Anh"), Last = Surname (e.g. "Pham"), Full = "Pham Duc Anh"
            Triple("$surname $given", given, surname) toGender gender
        } else {
            // Western / Romanized JP-KR-SG-TH style: First = Given (e.g. "Haruto"), Last = Surname (e.g. "Sato"), Full = "Haruto Sato"
            Triple("$given $surname", given, surname) toGender gender
        }
    }

    fun generateLocalFallbackPersona(
        emailOverride: String = "",
        customBirthdayDdMmYyyy: String = "",
        countryHint: String = ""
    ): IsolatedAiPersona {
        val picked = pickLocalLatinNameAndGender(countryHint)
        val name = picked.fullName
        val firstName = picked.firstName
        val lastName = picked.lastName
        val gender = picked.gender
        val parsedDob = AutoFillPolicyHelper.parseBirthdayForExecution(customBirthdayDdMmYyyy)
        val month = parsedDob?.first ?: (1..12).random()
        val day = parsedDob?.second ?: (1..28).random()
        val year = parsedDob?.third ?: randomBirthYearOver40()
        val emailLocal = name.lowercase(Locale.US).replace(Regex("[^a-z0-9]+"), "_").trim('_') + "_" + (1000..9999).random()
        val email = emailOverride.ifBlank { "${emailLocal}@vookmail.com" }
        val pass = generateNaturalPassword()
        val base32Chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
        val twoFa = (1..16).map { base32Chars.random() }.joinToString("")
        return IsolatedAiPersona(
            fullName = name,
            firstName = firstName,
            lastName = lastName,
            dobMonth = month,
            dobDay = day,
            dobYear = year,
            gender = gender,
            email = email,
            password = pass,
            twoFactorSecret = twoFa
        )
    }

    suspend fun generatePersona(
        @Suppress("UNUSED_PARAMETER") context: Context,
        profileName: String,
        countryHint: String,
        agentConfig: CustomAiAgentConfig? = null
    ): Pair<IsolatedAiPersona, TempMailboxSession> {
        val customDobRaw = agentConfig?.customBirthdayDdMmYyyy.orEmpty()
        val parsedCustomDob = AutoFillPolicyHelper.parseBirthdayForExecution(customDobRaw)
        val aiJson = tryGenerateAiPersonaJson(
            profileName = profileName,
            countryHint = countryHint,
            agentConfig = agentConfig
        )

        val fallback = generateLocalFallbackPersona(
            customBirthdayDdMmYyyy = customDobRaw,
            countryHint = countryHint
        )
        val json = aiJson?.let {
            try {
                JSONObject(it)
            } catch (_: Exception) {
                null
            }
        }

        val rawFullName = transliterateToLatinName(json?.optString("fullName").orEmpty())
        val rawFirstName = transliterateToLatinName(json?.optString("firstName").orEmpty())
        val rawLastName = transliterateToLatinName(json?.optString("lastName").orEmpty())

        val candidateFull = when {
            rawFullName.split(" ").size >= 2 -> rawFullName
            rawFirstName.isNotBlank() && rawLastName.isNotBlank() -> "$rawFirstName $rawLastName"
            else -> ""
        }
        val fullName = candidateFull.ifBlank { fallback.fullName }
        val parts = fullName.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        val useFallbackParts = candidateFull.isBlank()
        val firstName = if (!useFallbackParts && rawFirstName.isNotBlank()) {
            rawFirstName
        } else if (useFallbackParts) {
            fallback.firstName
        } else {
            parts.firstOrNull() ?: fallback.firstName
        }
        val lastName = if (!useFallbackParts && rawLastName.isNotBlank()) {
            rawLastName
        } else if (useFallbackParts) {
            fallback.lastName
        } else {
            parts.drop(1).joinToString(" ").ifBlank { fallback.lastName }
        }
        val month = parsedCustomDob?.first ?: (json?.optInt("dobMonth", fallback.dobMonth) ?: fallback.dobMonth).coerceIn(1, 12)
        val day = parsedCustomDob?.second ?: (json?.optInt("dobDay", fallback.dobDay) ?: fallback.dobDay).coerceIn(1, 28)
        val rawYear = json?.optInt("dobYear", fallback.dobYear) ?: fallback.dobYear
        val year = parsedCustomDob?.third ?: enforceBirthYearOver40(rawYear)
        val genderRaw = json?.optString("gender").orEmpty()
        val gender = if (genderRaw.contains("fem", ignoreCase = true) || genderRaw.contains("nữ", ignoreCase = true)) {
            "Female"
        } else if (genderRaw.contains("male", ignoreCase = true) || genderRaw.contains("nam", ignoreCase = true)) {
            "Male"
        } else {
            fallback.gender
        }
        val password = json?.optString("password")?.takeIf { it.length >= 8 } ?: fallback.password
        val rawTwoFa = json?.optString("twoFactorSecret").orEmpty().uppercase(Locale.US)
            .filter { it in 'A'..'Z' || it in '2'..'7' }
        val twoFa = if (rawTwoFa.length >= 16) rawTwoFa.take(16) else fallback.twoFactorSecret

        val localSlug = fullName.lowercase(Locale.US).replace(Regex("[^a-z0-9]"), "_").trim('_')
        val mailbox = IsolatedTempMailClient.createMailbox(localSlug)

        val persona = IsolatedAiPersona(
            fullName = fullName,
            firstName = firstName,
            lastName = lastName,
            dobMonth = month,
            dobDay = day,
            dobYear = year,
            gender = gender,
            email = mailbox.address,
            password = password,
            twoFactorSecret = twoFa
        )
        return persona to mailbox
    }

    private suspend fun tryGenerateAiPersonaJson(
        profileName: String,
        countryHint: String,
        agentConfig: CustomAiAgentConfig?
    ): String? {
        val currentYear = currentCalendarYear()
        val minBirthY = currentYear - 64
        val maxBirthY = currentYear - 42
        val targetRegion = countryHint.trim().ifBlank { "local/VPN" }
        val prompt = buildString {
            append("Hãy tạo một nhân thân đăng ký Facebook hoàn toàn mới, ngẫu nhiên và tự nhiên cho hồ sơ '$profileName' (vùng local: $targetRegion). ")
            append("BẮT BUỘC: fullName, firstName, lastName phải đặt theo chuẩn tên địa phương của vùng $targetRegion nhưng viết hoàn toàn bằng chữ phiên âm Latin ASCII KHÔNG DẤU (ví dụ VN: 'Nguyen Van Hung', JP: 'Haruto Sato', KR: 'Minjun Kim', TH: 'Somchai Srisai', tuyệt đối không dùng chữ tượng hình hay dấu tiếng Việt). ")
            append("TUỔI BẮT BUỘC TRÊN 40 TUỔI: dobYear ngẫu nhiên trong khoảng $minBirthY-$maxBirthY. ")
            append("Trả về JSON: fullName, firstName, lastName, dobMonth (1-12), dobDay (1-28), dobYear ($minBirthY-$maxBirthY), gender ('Male' hoặc 'Female'), password mạnh (>=10 ký tự có chữ hoa, thường, số, ký tự đặc biệt), twoFactorSecret (16 ký tự Base32 [A-Z2-7]).")
        }

        if (agentConfig?.isGeminiFree() == true) {
            val geminiRes = FirebaseGeminiFormAgent.generatePersonaJson(
                profileName = profileName,
                countryHint = countryHint,
                customSystemPrompt = agentConfig.systemPrompt,
                modelHint = agentConfig.modelName
            )
            geminiRes.getOrNull()?.let { return it }
        }

        val customAuth = agentConfig?.resolveEndpointAndKey()
        if (agentConfig != null && customAuth != null) {
            val customResult = callCustomEndpoint(agentConfig, customAuth.first, customAuth.second, prompt)
            if (!customResult.isNullOrBlank()) return customResult
        }

        val allowGroqEnvFallback = agentConfig == null ||
            (agentConfig.provider.isBlank() && agentConfig.agentName.isBlank()) ||
            GroqAgentConfig.isGroqProviderOrEndpoint(
                agentConfig.provider.ifBlank { agentConfig.agentName },
                agentConfig.endpointUrl
            )
        if (allowGroqEnvFallback) {
            val groqKey = GroqAgentConfig.readBuildConfigGroqKey()
            if (groqKey.isNotBlank()) {
                val groqFallback = callCustomEndpoint(
                    agent = agentConfig ?: CustomAiAgentConfig(
                        agentName = "Groq",
                        provider = GroqAgentConfig.GROQ_PROVIDER_NAME,
                        modelName = GroqAgentConfig.GROQ_DEFAULT_TEXT_MODEL
                    ),
                    endpointUrl = GroqAgentConfig.GROQ_CHAT_COMPLETIONS_ENDPOINT,
                    apiKey = groqKey,
                    prompt = prompt
                )
                if (!groqFallback.isNullOrBlank()) return groqFallback
            }
        }

        val allowNvidiaEnvFallback = agentConfig == null ||
            (agentConfig.provider.isBlank() && agentConfig.agentName.isBlank()) ||
            GroqAgentConfig.isNvidiaProviderOrEndpoint(
                agentConfig.provider.ifBlank { agentConfig.agentName },
                agentConfig.endpointUrl
            )
        if (allowNvidiaEnvFallback) {
            val nvidiaKey = GroqAgentConfig.readBuildConfigNvidiaKey()
            if (nvidiaKey.isNotBlank()) {
                val nvidiaFallback = callCustomEndpoint(
                    agent = agentConfig ?: CustomAiAgentConfig(
                        agentName = GroqAgentConfig.NVIDIA_PROVIDER_NAME,
                        provider = GroqAgentConfig.NVIDIA_PROVIDER_NAME,
                        modelName = GroqAgentConfig.NVIDIA_DEFAULT_TEXT_MODEL
                    ),
                    endpointUrl = GroqAgentConfig.NVIDIA_CHAT_COMPLETIONS_ENDPOINT,
                    apiKey = nvidiaKey,
                    prompt = prompt
                )
                if (!nvidiaFallback.isNullOrBlank()) return nvidiaFallback
            }
        }

        return FirebaseGeminiFormAgent.generatePersonaJson(
            profileName = profileName,
            countryHint = countryHint,
            customSystemPrompt = agentConfig?.systemPrompt.orEmpty(),
            modelHint = agentConfig?.modelName ?: FirebaseGeminiFormAgent.PRIMARY_MODEL
        ).getOrNull()
    }

    internal fun isTransientVisionFailure(e: Exception): Boolean {
        val msg = e.message.orEmpty().lowercase(Locale.US)
        if (e is SocketTimeoutException || e is IOException) {
            return true
        }
        return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(msg) ||
            listOf("unavailable", "overloaded", "rate limit", "too many requests", "timeout")
                .any { it in msg }
    }

    private fun isLikelyTextOnlyModel(modelName: String): Boolean {
        val m = modelName.trim().lowercase(Locale.US)
        if (m.isEmpty()) return false
        val hasVisionMarker = m.contains("vision") ||
            m.contains("scout") ||
            m.contains("maverick") ||
            m.contains("gpt-4o") ||
            m.contains("gpt-4-turbo") ||
            m.contains("gemini") ||
            m.contains("claude-3") ||
            m.contains("claude-4") ||
            m.contains("-vl") ||
            m.contains("vl-") ||
            m.contains("-vlm") ||
            m.contains("neva") ||
            m.contains("vila") ||
            m.contains("multimodal") ||
            m.contains("paligemma") ||
            m.contains("kosmos") ||
            m.contains("4v")
        if (hasVisionMarker) return false
        return m.contains("llama-3.3") ||
            m.contains("llama-3.1") ||
            m.contains("llama3") ||
            m.contains("nemotron") ||
            m.contains("deepseek") ||
            m.contains("mixtral") ||
            m.contains("gemma") ||
            m.contains("qwen") ||
            m.contains("gpt-3.5") ||
            m.contains("o1") ||
            m.contains("o3")
    }

    suspend fun solveCheckpoint282FromBitmap(
        @Suppress("UNUSED_PARAMETER") context: Context,
        screenshot: Bitmap,
        pageUrlHint: String,
        pageTextHint: String,
        agentConfig: CustomAiAgentConfig? = null,
        mlKitOcrHint: String = "",
        mlKitRecognizedNumbers: List<String> = emptyList(),
        domInteractiveMap: String = ""
    ): Result<CaptchaVisionDecision> = withContext(Dispatchers.IO) {
        var scaled: Bitmap? = null
        try {
            val maxW = 768
            val workingBitmap = if (screenshot.width > maxW) {
                val h = (screenshot.height * (maxW.toFloat() / screenshot.width)).toInt().coerceAtLeast(1)
                Bitmap.createScaledBitmap(screenshot, maxW, h, true).also { scaled = it }
            } else {
                screenshot
            }

            val ocrContextBlock = buildString {
                if (mlKitRecognizedNumbers.isNotEmpty()) {
                    append("Số ML Kit OCR đọc được trên ảnh: ${mlKitRecognizedNumbers.joinToString(", ")}\n")
                }
                if (mlKitOcrHint.isNotBlank()) {
                    append("Kết quả ML Kit OCR đầy đủ: $mlKitOcrHint\n")
                }
                if (domInteractiveMap.isNotBlank()) {
                    append("Phần tử DOM tương tác: ${domInteractiveMap.take(600)}\n")
                }
            }

            val visionPrompt = buildString {
                if (!agentConfig?.systemPrompt.isNullOrBlank()) {
                    append("Chỉ dẫn bổ sung từ AI Panel: ${agentConfig?.systemPrompt}\n")
                }
                append("Bạn đang điều khiển trình duyệt trong màn hình xác minh checkpoint 282 / CAPTCHA (URL: $pageUrlHint).\n")
                if (pageTextHint.isNotBlank()) {
                    append("Văn bản tóm tắt trên trang: ${pageTextHint.take(450)}\n")
                }
                if (ocrContextBlock.isNotBlank()) {
                    append(ocrContextBlock)
                    append("LƯU Ý QUAN TRỌNG: Nếu trên ảnh có thử thách nhập số/chữ và ML Kit đã đọc được số/mã khớp với hình, hãy lấy CHÍNH XÁC số/mã từ ML Kit điền vào captchaText (screenType = 'TEXT_CAPTCHA').\n")
                }
                append("Hãy quan sát thật kỹ ảnh chụp màn hình và phân tích chính xác bước tiếp theo:\n")
                append("1. Nếu có CAPTCHA chữ/số (hình ảnh ký tự hoặc dãy số kèm ô nhập): đặt screenType = 'TEXT_CAPTCHA', đọc chính xác từng số/ký tự vào captchaText (giữ đúng hoa/thường hoặc số, không thêm dấu cách thừa), và ghi buttonToClick = 'Continue' hoặc tên nút xác nhận trên màn hình.\n")
                append("2. Nếu có checkbox 'I'm not a robot' / 'Verify you're human': đặt screenType = 'CHECKBOX_CLICK', ghi buttonToClick và cung cấp thêm tapXNorm, tapYNorm (0.0..1.0) chính giữa ô checkbox.\n")
                append("3. Nếu có CAPTCHA kéo thả mảnh ghép / thanh trượt (slider puzzle / slide to verify / drag to fit): đặt screenType = 'SLIDER_DRAG', ghi tọa độ chuẩn hóa 0.0..1.0 của nút kéo (dragStartXNorm, dragStartYNorm) và đích cần kéo tới (dragEndXNorm, dragEndYNorm).\n")
                append("4. Nếu có lưới ảnh chọn ô (ví dụ lưới 3x3 đánh số 1..9 từ trái sang phải, trên xuống dưới; hoặc 4x4 đánh số 1..16): đặt screenType = 'IMAGE_GRID', liệt kê các chỉ số ô đúng vào gridIndices (1-based), và ghi buttonToClick = 'Verify' (hoặc 'Next'/'Skip').\n")
                append("5. Nếu là màn hình yêu cầu tải ảnh chân dung / selfie / video khuôn mặt (Upload a selfie / Upload photo): đặt screenType = 'SELFIE_UPLOAD'.\n")
                append("6. Nếu là màn hình khóa 180 ngày có nút 'Appeal', 'Disagree with decision', 'Request review', 'Continue': đặt screenType = 'APPEAL_BUTTON', ghi buttonToClick và tọa độ tapXNorm, tapYNorm của nút.\n")
                append("Giải thích ngắn gọn bằng tiếng Việt vào reasoning về những gì bạn nhìn thấy và đáp án bạn chọn.")
            }

            if (agentConfig?.isGeminiFree() == true) {
                return@withContext FirebaseGeminiFormAgent.solveCheckpoint282WithVision(
                    bitmap = workingBitmap,
                    prompt = visionPrompt,
                    customSystemPrompt = agentConfig.systemPrompt,
                    modelHint = agentConfig.modelName
                )
            }

            val allowGroqEnvFallback = agentConfig == null ||
                (agentConfig.provider.isBlank() && agentConfig.agentName.isBlank()) ||
                GroqAgentConfig.isGroqProviderOrEndpoint(
                    agentConfig.provider.ifBlank { agentConfig.agentName },
                    agentConfig.endpointUrl
                )
            val allowNvidiaEnvFallback = agentConfig == null ||
                (agentConfig.provider.isBlank() && agentConfig.agentName.isBlank()) ||
                GroqAgentConfig.isNvidiaProviderOrEndpoint(
                    agentConfig.provider.ifBlank { agentConfig.agentName },
                    agentConfig.endpointUrl
                )
            val resolvedAuth = agentConfig?.resolveEndpointAndKey()
                ?: (if (allowGroqEnvFallback) {
                    GroqAgentConfig.readBuildConfigGroqKey().takeIf { it.isNotBlank() }?.let {
                        GroqAgentConfig.GROQ_CHAT_COMPLETIONS_ENDPOINT to it
                    }
                } else null)
                ?: (if (allowNvidiaEnvFallback) {
                    GroqAgentConfig.readBuildConfigNvidiaKey().takeIf { it.isNotBlank() }?.let {
                        GroqAgentConfig.NVIDIA_CHAT_COMPLETIONS_ENDPOINT to it
                    }
                } else null)

            if (resolvedAuth == null) {
                return@withContext FirebaseGeminiFormAgent.solveCheckpoint282WithVision(
                    bitmap = workingBitmap,
                    prompt = visionPrompt,
                    customSystemPrompt = agentConfig?.systemPrompt.orEmpty(),
                    modelHint = agentConfig?.modelName ?: FirebaseGeminiFormAgent.PRIMARY_MODEL
                )
            }

            val isResolvedNvidia = GroqAgentConfig.isNvidiaProviderOrEndpoint("", resolvedAuth.first)
            val effectiveAgent = agentConfig ?: CustomAiAgentConfig(
                agentName = if (isResolvedNvidia) GroqAgentConfig.NVIDIA_PROVIDER_NAME else GroqAgentConfig.GROQ_PROVIDER_NAME,
                provider = if (isResolvedNvidia) GroqAgentConfig.NVIDIA_PROVIDER_NAME else GroqAgentConfig.GROQ_PROVIDER_NAME,
                endpointUrl = resolvedAuth.first,
                apiKey = resolvedAuth.second,
                modelName = if (isResolvedNvidia) GroqAgentConfig.NVIDIA_DEFAULT_VISION_MODEL else GroqAgentConfig.GROQ_DEFAULT_VISION_MODEL
            )

            val hasMlKitReading = mlKitRecognizedNumbers.isNotEmpty() || mlKitOcrHint.isNotBlank()
            if (hasMlKitReading && isLikelyTextOnlyModel(effectiveAgent.modelName)) {
                val textOnlyRes = callTextCaptchaEndpointWithMlKit(
                    agent = effectiveAgent,
                    endpointUrl = resolvedAuth.first,
                    apiKey = resolvedAuth.second,
                    prompt = visionPrompt
                )
                if (textOnlyRes.isSuccess) {
                    return@withContext textOnlyRes
                }
            }

            val visionRes = callCustomVisionEndpoint(
                agent = effectiveAgent,
                endpointUrl = resolvedAuth.first,
                apiKey = resolvedAuth.second,
                bitmap = workingBitmap,
                prompt = visionPrompt
            )
            if (visionRes.isFailure && hasMlKitReading) {
                val fallbackTextRes = callTextCaptchaEndpointWithMlKit(
                    agent = effectiveAgent,
                    endpointUrl = resolvedAuth.first,
                    apiKey = resolvedAuth.second,
                    prompt = visionPrompt
                )
                if (fallbackTextRes.isSuccess) {
                    return@withContext fallbackTextRes
                }
            }
            visionRes
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "solveCheckpoint282FromBitmap failed", e)
            Result.failure(e)
        } finally {
            scaled?.let { bmp ->
                if (bmp !== screenshot && !bmp.isRecycled) {
                    bmp.recycle()
                }
            }
        }
    }

    private fun callCustomVisionEndpoint(
        agent: CustomAiAgentConfig,
        endpointUrl: String,
        apiKey: String,
        bitmap: Bitmap,
        prompt: String
    ): Result<CaptchaVisionDecision> {
        return try {
            val baos = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, 88, baos)
            val b64 = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)

            val contentArr = JSONArray().apply {
                put(JSONObject().put("type", "text").put("text", prompt))
                put(
                    JSONObject()
                        .put("type", "image_url")
                        .put("image_url", JSONObject().put("url", "data:image/jpeg;base64,$b64"))
                )
            }
            val model = GroqAgentConfig.resolveVisionModel(endpointUrl, agent.modelName)
            val payload = JSONObject().apply {
                put("model", model)
                put(
                    "messages",
                    JSONArray().apply {
                        put(
                            JSONObject()
                                .put("role", "system")
                                .put(
                                    "content",
                                    "Trả về DUY NHẤT JSON object hợp lệ với các khóa: screenType, captchaText, buttonToClick, gridIndices (array int), tapXNorm, tapYNorm, dragStartXNorm, dragStartYNorm, dragEndXNorm, dragEndYNorm, reasoning."
                                )
                        )
                        put(JSONObject().put("role", "user").put("content", contentArr))
                    }
                )
                if (GroqAgentConfig.isGroqProviderOrEndpoint(agent.provider.ifBlank { agent.agentName }, endpointUrl)) {
                    put("response_format", JSONObject().put("type", "json_object"))
                }
                put("temperature", 0.15)
                put("max_tokens", 1024)
            }
            val req = Request.Builder()
                .url(endpointUrl.trim())
                .addHeader("Authorization", "Bearer ${apiKey.trim()}")
                .addHeader("Accept", "application/json")
                .addHeader("Content-Type", "application/json")
                .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            httpClient.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val errDetail = GroqDiagnosticClient.extractGroqErrorDetail(raw)
                    return Result.failure(
                        IllegalStateException("Vision API lỗi HTTP ${resp.code}" + if (errDetail.isNotBlank()) ": $errDetail" else "")
                    )
                }
                val text = GroqDiagnosticClient.stripThinkingTags(
                    JSONObject(raw)
                        .optJSONArray("choices")
                        ?.optJSONObject(0)
                        ?.optJSONObject("message")
                        ?.optString("content")
                        .orEmpty()
                        .trim()
                )
                val s = text.indexOf('{')
                val e = text.lastIndexOf('}')
                if (s !in 0 until e) {
                    return Result.failure(IllegalStateException("AI Vision trả về định dạng không hợp lệ."))
                }
                val root = JSONObject(text.substring(s, e + 1))
                val arr = root.optJSONArray("gridIndices")
                val indices = buildList {
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            val v = arr.optInt(i, -1)
                            if (v > 0) add(v)
                        }
                    }
                }
                Result.success(
                    CaptchaVisionDecision(
                        screenType = root.optString("screenType", "NONE"),
                        captchaText = root.optString("captchaText").trim(),
                        buttonToClick = root.optString("buttonToClick").trim(),
                        gridIndices = indices,
                        tapXNorm = root.optDouble("tapXNorm", -1.0).toFloat(),
                        tapYNorm = root.optDouble("tapYNorm", -1.0).toFloat(),
                        dragStartXNorm = root.optDouble("dragStartXNorm", -1.0).toFloat(),
                        dragStartYNorm = root.optDouble("dragStartYNorm", -1.0).toFloat(),
                        dragEndXNorm = root.optDouble("dragEndXNorm", -1.0).toFloat(),
                        dragEndYNorm = root.optDouble("dragEndYNorm", -1.0).toFloat(),
                        reasoning = root.optString("reasoning").trim()
                    )
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "Custom AI Vision endpoint failed", e)
            Result.failure(e)
        }
    }

    private fun parseCaptchaDecisionFromJson(rawContent: String): Result<CaptchaVisionDecision> {
        val text = GroqDiagnosticClient.stripThinkingTags(rawContent.trim())
        val s = text.indexOf('{')
        val e = text.lastIndexOf('}')
        if (s !in 0 until e) {
            return Result.failure(IllegalStateException("AI Agent trả về định dạng không hợp lệ."))
        }
        val root = JSONObject(text.substring(s, e + 1))
        val arr = root.optJSONArray("gridIndices")
        val indices = buildList {
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val v = arr.optInt(i, -1)
                    if (v > 0) add(v)
                }
            }
        }
        return Result.success(
            CaptchaVisionDecision(
                screenType = root.optString("screenType", "NONE"),
                captchaText = root.optString("captchaText").trim(),
                buttonToClick = root.optString("buttonToClick").trim(),
                gridIndices = indices,
                tapXNorm = root.optDouble("tapXNorm", -1.0).toFloat(),
                tapYNorm = root.optDouble("tapYNorm", -1.0).toFloat(),
                dragStartXNorm = root.optDouble("dragStartXNorm", -1.0).toFloat(),
                dragStartYNorm = root.optDouble("dragStartYNorm", -1.0).toFloat(),
                dragEndXNorm = root.optDouble("dragEndXNorm", -1.0).toFloat(),
                dragEndYNorm = root.optDouble("dragEndYNorm", -1.0).toFloat(),
                reasoning = root.optString("reasoning").trim()
            )
        )
    }

    private fun callTextCaptchaEndpointWithMlKit(
        agent: CustomAiAgentConfig,
        endpointUrl: String,
        apiKey: String,
        prompt: String
    ): Result<CaptchaVisionDecision> {
        return try {
            val model = GroqAgentConfig.resolveTextModel(endpointUrl, agent.modelName)
            val payload = JSONObject().apply {
                put("model", model)
                put(
                    "messages",
                    JSONArray().apply {
                        put(
                            JSONObject()
                                .put("role", "system")
                                .put(
                                    "content",
                                    "Bạn nhận kết quả đọc số/chữ từ ML Kit OCR. Trả về DUY NHẤT JSON object hợp lệ với các khóa: screenType, captchaText, buttonToClick, gridIndices (array int), tapXNorm, tapYNorm, dragStartXNorm, dragStartYNorm, dragEndXNorm, dragEndYNorm, reasoning."
                                )
                        )
                        put(JSONObject().put("role", "user").put("content", prompt))
                    }
                )
                if (GroqAgentConfig.isGroqProviderOrEndpoint(agent.provider.ifBlank { agent.agentName }, endpointUrl)) {
                    put("response_format", JSONObject().put("type", "json_object"))
                }
                put("temperature", 0.1)
                put("max_tokens", 1024)
            }
            val req = Request.Builder()
                .url(endpointUrl.trim())
                .addHeader("Authorization", "Bearer ${apiKey.trim()}")
                .addHeader("Accept", "application/json")
                .addHeader("Content-Type", "application/json")
                .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            httpClient.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val errDetail = GroqDiagnosticClient.extractGroqErrorDetail(raw)
                    return Result.failure(
                        IllegalStateException("Text CAPTCHA API lỗi HTTP ${resp.code}" + if (errDetail.isNotBlank()) ": $errDetail" else "")
                    )
                }
                val content = JSONObject(raw)
                    .optJSONArray("choices")
                    ?.optJSONObject(0)
                    ?.optJSONObject("message")
                    ?.optString("content")
                    .orEmpty()
                parseCaptchaDecisionFromJson(content)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Text CAPTCHA ML Kit handoff failed", e)
            Result.failure(e)
        }
    }

    private suspend fun callCustomEndpoint(
        agent: CustomAiAgentConfig,
        endpointUrl: String,
        apiKey: String,
        prompt: String
    ): String? = withContext(Dispatchers.IO) {
        try {
            val sys = buildString {
                if (agent.systemPrompt.isNotBlank()) append(agent.systemPrompt).append("\n")
                append("Trả về DUY NHẤT JSON object hợp lệ (không markdown) với các khóa: fullName, firstName, lastName, dobMonth, dobDay, dobYear, gender, password, twoFactorSecret.")
            }
            val model = GroqAgentConfig.resolveTextModel(endpointUrl, agent.modelName)
            val payload = JSONObject().apply {
                put("model", model)
                put(
                    "messages",
                    JSONArray().apply {
                        put(JSONObject().put("role", "system").put("content", sys))
                        put(JSONObject().put("role", "user").put("content", prompt))
                    }
                )
                if (GroqAgentConfig.isGroqProviderOrEndpoint(agent.provider.ifBlank { agent.agentName }, endpointUrl)) {
                    put("response_format", JSONObject().put("type", "json_object"))
                }
                put("temperature", 0.85)
                put("max_tokens", 1024)
            }
            val req = Request.Builder()
                .url(endpointUrl.trim())
                .addHeader("Authorization", "Bearer ${apiKey.trim()}")
                .addHeader("Accept", "application/json")
                .addHeader("Content-Type", "application/json")
                .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null
                val raw = resp.body?.string().orEmpty()
                val root = JSONObject(raw)
                val rawContent = root.optJSONArray("choices")
                    ?.optJSONObject(0)
                    ?.optJSONObject("message")
                    ?.optString("content")
                    .orEmpty()
                    .trim()
                val content = GroqDiagnosticClient.stripThinkingTags(rawContent)
                val start = content.indexOf('{')
                val end = content.lastIndexOf('}')
                if (start in 0 until end) content.substring(start, end + 1) else null
            }
        } catch (e: Exception) {
            Log.w(TAG, "Custom AI agent endpoint failed in isolated process", e)
            null
        }
    }

    fun buildForceEnglishJs(): String = """
        (function(){
            try {
                document.cookie = 'locale=en_US; path=/; domain=.facebook.com; max-age=31536000';
                document.cookie = 'locale=en_US; path=/; max-age=31536000';
                if(document.documentElement){
                    document.documentElement.lang = 'en-US';
                }

                var host = (window.location && window.location.hostname ? window.location.hostname : '').toLowerCase();
                if(host.indexOf('facebook.com') >= 0){
                    var pathname = (window.location && window.location.pathname ? window.location.pathname : '').toLowerCase();
                    var search = (window.location && window.location.search ? window.location.search : '');
                    var txt = ((document.body && document.body.innerText) ? document.body.innerText : '').toLowerCase();
                    var isCheckpoint282 = /checkpoint|282/.test(pathname) ||
                        /suspended|180 days|disagree with decision|confirm you.?re human|tài khoản của bạn đã bị tạm khóa|bạn có 180 ngày|xác nhận bạn là người thật|không đồng ý với quyết định|tải ảnh của bạn|khiếu nại/.test(txt);

                    if(isCheckpoint282){
                        var hasNonEnglishUi = /tạm khóa|khiếu nại|không đồng ý|xác nhận bạn là người thật|bạn có 180 ngày|tải ảnh|nhập các ký tự|mã bảo mật|đăng xuất|tiếp tục/.test(txt);
                        var hasNonEnLocaleParam = /([?&])locale=(?!en_us\b)/i.test(search);
                        var guardKey = '__pv_fb282_en_' + pathname;
                        var alreadyTried = false;
                        try { alreadyTried = !!sessionStorage.getItem(guardKey); } catch(_e){}

                        if((hasNonEnglishUi || hasNonEnLocaleParam) && !alreadyTried){
                            try { sessionStorage.setItem(guardKey, '1'); } catch(_e){}
                            var enLink = Array.from(document.querySelectorAll('a, button, div[role="button"], span')).find(function(el){
                                var label = ((el.innerText || el.textContent || '') + '').trim();
                                var href = (el.getAttribute && el.getAttribute('href')) || '';
                                return /^English\s*(\(US\))?$/i.test(label) || /locale=en_US/i.test(href);
                            });
                            if(enLink){
                                try { enLink.click(); return 'CLICKED_EN_LINK'; } catch(_e){}
                            }
                            var u = new URL(window.location.href);
                            if(u.searchParams.get('locale') !== 'en_US'){
                                u.searchParams.set('locale', 'en_US');
                                window.location.replace(u.toString());
                                return 'REPLACED_LOCALE_EN';
                            }
                        }
                    }
                }
            } catch(e) {}
            return 'EN_PINNED';
        })();
    """.trimIndent()

    private const val JS_HELPERS = """
        function isVisible(el){
            if(!el) return false;
            var cur = el;
            while(cur && cur.nodeType === 1){
                if(cur.hasAttribute && (cur.hasAttribute('hidden') || cur.hasAttribute('inert') || cur.getAttribute('aria-hidden') === 'true')) return false;
                var cst = window.getComputedStyle(cur);
                if(!cst || cst.display === 'none' || cst.visibility === 'hidden' || cst.opacity === '0') return false;
                cur = cur.parentElement;
            }
            if(el.disabled) return false;
            var st = window.getComputedStyle(el);
            if(st.display === 'contents'){
                return el.children && el.children.length > 0;
            }
            var rects = el.getClientRects ? el.getClientRects() : [];
            var r = el.getBoundingClientRect();
            if(r.width > 0 && r.height > 0){
                var vw = Math.max(1, window.innerWidth || 360);
                if(r.right <= 2 || r.left >= vw - 2) return false;
                return true;
            }
            return rects.length > 0;
        }
        function isSplashButtonActiveAndVisible(el){
            if(!isVisible(el) || isDisabledEl(el)) return false;
            if(!el.getBoundingClientRect) return false;
            var vw = Math.max(1, window.innerWidth || 360);
            var vh = Math.max(1, window.innerHeight || 640);
            var r = el.getBoundingClientRect();
            if(r.width < 20 || r.height < 16) return false;
            if(r.bottom <= 4 || r.top >= vh - 4 || r.right <= 4 || r.left >= vw - 4) return false;
            try {
                var cx = Math.round(r.left + r.width * 0.5);
                var cy = Math.round(r.top + r.height * 0.5);
                var hit = document.elementFromPoint(cx, cy);
                if(hit && !(el === hit || el.contains(hit) || hit.contains(el))){
                    return false;
                }
            } catch(_e){}
            return true;
        }
        function isDisabledEl(el){
            if(!el) return true;
            if(el.disabled) return true;
            var ariaDis = el.getAttribute && el.getAttribute('aria-disabled');
            if(ariaDis === 'true') return true;
            var st = window.getComputedStyle(el);
            if(st && (st.pointerEvents === 'none' || parseFloat(st.opacity || '1') < 0.65)) return true;
            var parentBtn = el.closest ? el.closest('button, [role="button"], a') : null;
            if(parentBtn && parentBtn !== el){
                if(parentBtn.disabled || (parentBtn.getAttribute && parentBtn.getAttribute('aria-disabled') === 'true')) return true;
                var pst = window.getComputedStyle(parentBtn);
                if(pst && (pst.pointerEvents === 'none' || parseFloat(pst.opacity || '1') < 0.65)) return true;
            }
            return false;
        }
        function applyNativeInputValue(el, val){
            if(!el) return;
            var proto = (el.tagName === 'TEXTAREA' && window.HTMLTextAreaElement)
                ? window.HTMLTextAreaElement.prototype
                : window.HTMLInputElement.prototype;
            var desc = Object.getOwnPropertyDescriptor(proto, 'value');
            if(desc && desc.set){ desc.set.call(el, val); } else { el.value = val; }
            if(el._valueTracker){ try { el._valueTracker.setValue(''); } catch(_e){} }
        }
        function dispatchKeyEvents(el, ch){
            try {
                var keyStr = ch ? String(ch) : 'Unidentified';
                var codePoint = keyStr.length === 1 ? keyStr.charCodeAt(0) : 0;
                el.dispatchEvent(new KeyboardEvent('keydown', { key: keyStr, keyCode: codePoint, which: codePoint, bubbles: true, cancelable: true }));
                try {
                    if(typeof InputEvent !== 'undefined'){
                        el.dispatchEvent(new InputEvent('beforeinput', { data: keyStr, inputType: 'insertText', bubbles: true, cancelable: true }));
                        el.dispatchEvent(new InputEvent('input', { data: keyStr, inputType: 'insertText', bubbles: true, cancelable: true }));
                    } else {
                        el.dispatchEvent(new Event('input', { bubbles: true, cancelable: true }));
                    }
                } catch(_ie) {
                    el.dispatchEvent(new Event('input', { bubbles: true, cancelable: true }));
                }
                el.dispatchEvent(new KeyboardEvent('keyup', { key: keyStr, keyCode: codePoint, which: codePoint, bubbles: true, cancelable: true }));
            } catch(_e){}
        }
        function setNative(el, val){
            if(!el) return;
            try {
                el.scrollIntoView({behavior:'auto', block:'center'});
                try { el.dispatchEvent(new FocusEvent('focusin', {bubbles:true})); } catch(_fe){}
                el.focus();
                if(el.tagName === 'SELECT'){
                    var targetStr = String(val).trim().toLowerCase();
                    var opts = Array.from(el.options || []);
                    var match = opts.find(function(o){ return String(o.value).trim().toLowerCase() === targetStr; })
                        || opts.find(function(o){ return String(parseInt(o.value, 10)) === String(parseInt(targetStr, 10)); })
                        || opts.find(function(o){ return (o.text || '').trim().toLowerCase() === targetStr; })
                        || opts.find(function(o){
                            var ot = (o.text || '').trim().toLowerCase();
                            if(targetStr === 'female' || targetStr === 'nữ') return /^(female|nữ)$/i.test(ot);
                            if(targetStr === 'male' || targetStr === 'nam') return /^(male|nam)$/i.test(ot);
                            return false;
                        });
                    var finalVal = match ? match.value : String(val);
                    var sDesc = Object.getOwnPropertyDescriptor(window.HTMLSelectElement.prototype, 'value');
                    if(sDesc && sDesc.set){ sDesc.set.call(el, finalVal); } else { el.value = finalVal; }
                    el.dispatchEvent(new Event('input', {bubbles:true, cancelable:true}));
                    el.dispatchEvent(new Event('change', {bubbles:true, cancelable:true}));
                } else {
                    var strVal = String(val || '');
                    applyNativeInputValue(el, strVal);
                    var lastCh = strVal.length > 0 ? strVal.charAt(strVal.length - 1) : '';
                    dispatchKeyEvents(el, lastCh);
                    el.dispatchEvent(new Event('change', {bubbles:true, cancelable:true}));
                }
                el.dispatchEvent(new Event('blur', {bubbles:true}));
            } catch(e) {
                try { el.value = val; } catch(_e){}
            }
        }
        function isBlockedRecoveryNode(el){
            if(!el) return false;
            var txt = ((el.innerText || el.textContent || el.value || el.getAttribute && el.getAttribute('aria-label') || '') + '').replace(/\s+/g, ' ').trim();
            var href = (el.getAttribute && el.getAttribute('href') || '');
            return /\b(find my account|find your account|find account|already have an account|i already have an account|log into another account|forgot(?:ten)? password|forgot account|tìm tài khoản|đã có tài khoản|quên mật khẩu)\b/i.test(txt)
                || /\/login\/identify|\/recover\//i.test(href);
        }
        function isBackOrDismissControl(el){
            if(!el) return false;
            var txt = ((el.innerText || el.textContent || el.value || el.getAttribute && el.getAttribute('aria-label') || el.getAttribute && el.getAttribute('title') || '') + '').replace(/\s+/g, ' ').trim();
            return /^(back|go back|navigate up|previous|cancel|quay lại|trở lại|hủy)$/i.test(txt);
        }
        function resolveTargetElementByTidOrHint(tid, fieldHint){
            var el = tid ? document.querySelector('[data-pv-human-target="' + tid + '"]') : null;
            if(el && el.isConnected) return el;
            var active = document.activeElement;
            if(active && (active.tagName === 'INPUT' || active.tagName === 'TEXTAREA') && isVisible(active)){
                if(tid){ try { active.setAttribute('data-pv-human-target', tid); } catch(_e){} }
                return active;
            }
            var inps = Array.from(document.querySelectorAll('input, textarea, select')).filter(isVisible);
            var h = String(fieldHint || '').toLowerCase();
            var matched = null;
            if(h.indexOf('email') >= 0){
                matched = inps.find(function(i){ return i.type === 'email' || /email|contactpoint/i.test((i.name||'') + ' ' + (i.getAttribute('aria-label')||'') + ' ' + (i.placeholder||'')); });
            } else if(h.indexOf('mật khẩu') >= 0 || h.indexOf('pass') >= 0){
                matched = inps.find(function(i){ return i.type === 'password' || /pass/i.test((i.name||'') + ' ' + (i.getAttribute('aria-label')||'')); });
            } else if(h === 'tên' || h.indexOf('first') >= 0){
                matched = inps.find(function(i){ return /first|tên/i.test((i.name||'') + ' ' + (i.getAttribute('aria-label')||'') + ' ' + (i.placeholder||'')); }) || inps[0];
            } else if(h === 'họ' || h.indexOf('last') >= 0){
                matched = inps.find(function(i){ return /last|surname|họ/i.test((i.name||'') + ' ' + (i.getAttribute('aria-label')||'') + ' ' + (i.placeholder||'')); }) || (inps.length > 1 ? inps[1] : null);
            } else if(h.indexOf('ngày sinh') >= 0 || h.indexOf('sinh') >= 0 || h.indexOf('birth') >= 0){
                matched = inps.find(function(i){ return i.type === 'date' || /birth|dob|month|day|year|sinh/i.test((i.name||'') + ' ' + (i.getAttribute('aria-label')||'') + ' ' + (i.placeholder||'')); })
                    || inps[0];
            } else if(h.indexOf('captcha') >= 0){
                matched = inps.find(function(i){
                    return /captcha|security|answer|digit|number|character|code|ký tự|mã|số/i.test((i.name||'') + ' ' + (i.id||'') + ' ' + (i.getAttribute('aria-label')||'') + ' ' + (i.placeholder||'') + ' ' + (i.getAttribute('inputmode')||''));
                }) || inps.find(function(i){
                    return (i.type === 'text' || i.type === 'number' || i.type === 'tel' || !i.type) && !/search|email|pass/i.test((i.name||'') + ' ' + (i.type||''));
                });
            }
            if(matched && tid){
                try { matched.setAttribute('data-pv-human-target', tid); } catch(_e){}
            }
            return matched;
        }
        function smartClick(el){
            if(!el) return false;
            var target = el.closest ? (el.closest('a, button, [role="button"], [role="radio"], [role="option"], [role="menuitem"], [role="menuitemradio"], [role="listitem"], label') || el) : el;
            if(isBlockedRecoveryNode(el) || isBlockedRecoveryNode(target)) return false;
            try {
                var vh0 = Math.max(1, window.innerHeight || 640);
                var r0 = target.getBoundingClientRect ? target.getBoundingClientRect() : null;
                if(r0 && (r0.top < 40 || r0.bottom > vh0 - 40)){
                    target.scrollIntoView({behavior:'smooth', block:'center'});
                }
            } catch(_e){}
            try {
                var r = target.getBoundingClientRect ? target.getBoundingClientRect() : null;
                var jx = 0.28 + ((Math.random() + Math.random()) * 0.5) * 0.44;
                var jy = 0.30 + ((Math.random() + Math.random()) * 0.5) * 0.40;
                var px = (r && r.width > 0) ? Math.round(r.left + r.width * jx) : 0;
                var py = (r && r.height > 0) ? Math.round(r.top + r.height * jy) : 0;
                if(typeof PointerEvent !== 'undefined'){
                    target.dispatchEvent(new PointerEvent('pointerdown', {bubbles:true, cancelable:true, view:window, clientX:px, clientY:py, button:0, buttons:1}));
                }
                target.dispatchEvent(new MouseEvent('mousedown', {bubbles:true, cancelable:true, view:window, clientX:px, clientY:py, button:0, buttons:1}));
                if(typeof PointerEvent !== 'undefined'){
                    target.dispatchEvent(new PointerEvent('pointerup', {bubbles:true, cancelable:true, view:window, clientX:px, clientY:py, button:0, buttons:0}));
                }
                target.dispatchEvent(new MouseEvent('mouseup', {bubbles:true, cancelable:true, view:window, clientX:px, clientY:py, button:0, buttons:0}));
            } catch(_e){}
            try { target.click(); } catch(_e){}
            return true;
        }
        function elementViewportCoords(el){
            if(!el || !el.getBoundingClientRect) return { xNorm: -1, yNorm: -1, needsScroll: false };
            var vw = Math.max(1, window.innerWidth || 360);
            var vh = Math.max(1, window.innerHeight || 640);
            var r = el.getBoundingClientRect();
            var needsScroll = (r.top < 56 || r.bottom > vh - 56 || r.left < 0 || r.right > vw);
            if(needsScroll){
                try { el.scrollIntoView({behavior:'smooth', block:'center'}); } catch(_e){}
                r = el.getBoundingClientRect();
            }
            if(r.width <= 0 || r.height <= 0) return { xNorm: -1, yNorm: -1, needsScroll: needsScroll };
            var jx = 0.28 + ((Math.random() + Math.random()) * 0.5) * 0.44;
            var jy = 0.30 + ((Math.random() + Math.random()) * 0.5) * 0.40;
            var xNorm = Math.max(0.03, Math.min(0.97, (r.left + r.width * jx) / vw));
            var yNorm = Math.max(0.03, Math.min(0.97, (r.top + r.height * jy) / vh));
            return { xNorm: Number(xNorm.toFixed(4)), yNorm: Number(yNorm.toFixed(4)), needsScroll: needsScroll };
        }
    """

    fun buildFillLoginJs(emailOrUid: String, password: String): String {
        val qUser = JSONObject.quote(emailOrUid)
        val qPass = JSONObject.quote(password)
        return """
            (function(){
                $JS_HELPERS
                var inputs = Array.from(document.querySelectorAll('input')).filter(isVisible);
                var u = document.querySelector('input[name="email"], #m_login_email, input[type="email"]')
                    || inputs.find(function(i){ return /mobile|email|phone|số điện thoại/i.test((i.getAttribute('aria-label')||'') + ' ' + (i.placeholder||'')); })
                    || inputs.find(function(i){ return i.type === 'text' || i.type === 'email' || i.type === 'tel'; });
                var p = document.querySelector('input[name="pass"], #m_login_password, input[type="password"]')
                    || inputs.find(function(i){ return i.type === 'password'; });
                if(u) setNative(u, $qUser);
                if(p) setNative(p, $qPass);
                return !!(u && p);
            })();
        """.trimIndent()
    }

    fun buildFillOtpJs(otpCode: String, autoSubmit: Boolean = true): String {
        val qOtp = JSONObject.quote(otpCode.trim())
        val submitFlag = if (autoSubmit) "true" else "false"
        return """
            (function(){
                $JS_HELPERS
                var codeStr = String($qOtp || '').trim();
                if(!codeStr) return false;
                var inputs = Array.from(document.querySelectorAll('input')).filter(isVisible);
                var filled = false;

                var singleBoxes = inputs.filter(function(i){
                    return (i.maxLength === 1 || i.getAttribute('maxlength') === '1') &&
                        (i.type === 'text' || i.type === 'tel' || i.type === 'number' || !i.type);
                });
                if(singleBoxes.length >= 4 && codeStr.length >= singleBoxes.length){
                    for(var k = 0; k < singleBoxes.length; k++){
                        setNative(singleBoxes[k], codeStr.charAt(k));
                    }
                    filled = true;
                } else {
                    var inp = document.querySelector('input[name="code"], input[name="n"], input[name="conf_code"], input[name="approvals_code"], #approvals_code, input[autocomplete="one-time-code"]')
                        || inputs.find(function(i){ return /code|otp|pin|mã|confirm/i.test((i.name||'') + ' ' + (i.id||'') + ' ' + (i.getAttribute('aria-label')||'') + ' ' + (i.placeholder||'')); })
                        || inputs.find(function(i){ return i.type === 'number' || i.type === 'tel' || i.type === 'text'; });
                    if(inp){
                        setNative(inp, codeStr);
                        filled = true;
                    }
                }

                if(filled && $submitFlag){
                    var btns = Array.from(document.querySelectorAll('button, div[role="button"], span[role="button"], input[type="submit"], a[role="button"]')).filter(isVisible);
                    var submitBtn = btns.find(function(b){
                        var t = (b.innerText || b.value || b.getAttribute('aria-label') || '').replace(/\s+/g, ' ').trim();
                        return /^(Next|Continue|Confirm|Verify|Submit|Done|OK|Tiếp|Tiếp theo|Tiếp tục|Xác nhận|Xác minh|Gửi|Hoàn tất)$/i.test(t);
                    }) || document.querySelector('button[type="submit"], input[type="submit"]');
                    if(submitBtn){
                        setTimeout(function(){ try { smartClick(submitBtn); } catch(_e){} }, 420 + Math.floor(Math.random() * 280));
                    }
                }
                return filled;
            })();
        """.trimIndent()
    }

    fun buildFillCaptchaJs(captchaCode: String, submitButtonText: String = "", autoSubmit: Boolean = true): String {
        val qCode = JSONObject.quote(captchaCode.trim())
        val qBtn = JSONObject.quote(submitButtonText)
        val submitFlag = if (autoSubmit) "true" else "false"
        return """
            (function(){
                $JS_HELPERS
                var inputs = Array.from(document.querySelectorAll('input')).filter(isVisible);
                var inp = document.querySelector('input[name*="captcha" i], input[id*="captcha" i], input[name*="security" i], input[name*="answer" i], input[name*="digit" i], input[name*="number" i]')
                    || inputs.find(function(i){ return /captcha|character|security|code|text|number|digit|numeric|type the text|ký tự|mã|số/i.test((i.name||'') + ' ' + (i.id||'') + ' ' + (i.getAttribute('aria-label')||'') + ' ' + (i.placeholder||'') + ' ' + (i.getAttribute('inputmode')||'')); })
                    || inputs.find(function(i){ return i.type === 'text' || i.type === 'number' || i.type === 'tel' || !i.type; });
                if(!inp) return false;
                setNative(inp, $qCode);
                if($submitFlag){
                    var wanted = ($qBtn || '').toLowerCase();
                    var btns = Array.from(document.querySelectorAll('button, div[role="button"], span[role="button"], input[type="submit"], a[role="button"]')).filter(isVisible);
                    var submitBtn = (wanted ? btns.find(function(b){ return ((b.innerText||b.value||b.getAttribute('aria-label')||'').trim().toLowerCase()).indexOf(wanted) >= 0; }) : null)
                        || btns.find(function(b){ return /^(Continue|Submit|Next|Verify|Confirm|Check|Tiếp|Tiếp tục|Gửi|Xác nhận|Xác minh)$/i.test((b.innerText||b.value||b.getAttribute('aria-label')||'').replace(/\s+/g, ' ').trim()); })
                        || document.querySelector('button[type="submit"], input[type="submit"]');
                    if(submitBtn){
                        setTimeout(function(){ try { smartClick(submitBtn); } catch(_e){} }, 460 + Math.floor(Math.random() * 290));
                    }
                }
                return true;
            })();
        """.trimIndent()
    }

    fun buildClickButtonByTextJs(buttonText: String): String {
        val qBtn = JSONObject.quote(buttonText)
        return """
            (function(){
                $JS_HELPERS
                var wanted = ($qBtn || '').trim().toLowerCase();
                if(/\b(find my account|find your account|find account|already have an account|i already have an account|tìm tài khoản|đã có tài khoản)\b/i.test(wanted)){
                    return false;
                }
                var nodes = Array.from(document.querySelectorAll('a, button, [role="button"], [role="checkbox"], input[type="checkbox"], input[type="submit"], input[type="button"], label, div[tabindex="0"], span[tabindex="0"]')).filter(function(el){
                    return isVisible(el) && !isBlockedRecoveryNode(el);
                });
                var match = nodes.find(function(el){
                    var t = ((el.innerText || el.textContent || el.value || el.getAttribute('aria-label') || '') + '').replace(/\s+/g, ' ').trim().toLowerCase();
                    return wanted && (t === wanted || (t.length <= 60 && t.indexOf(wanted) >= 0));
                });
                if(!match && /robot|human|captcha/i.test(wanted)){
                    match = document.querySelector('[role="checkbox"], input[type="checkbox"], .recaptcha-checkbox-border');
                }
                if(match && !isBlockedRecoveryNode(match)){
                    if(/^(?:get started|bắt đầu)$/i.test(wanted) && !isSplashButtonActiveAndVisible(match)){
                        return false;
                    }
                    smartClick(match);
                    return true;
                }
                return false;
            })();
        """.trimIndent()
    }

    fun buildClickImageGridTilesJs(indices: List<Int>): String {
        val arrJson = JSONArray(indices).toString()
        return """
            (function(){
                $JS_HELPERS
                var targetIndices = $arrJson;
                var tiles = Array.from(document.querySelectorAll('.rc-imageselect-tile, td[role="button"], td img, [role="gridcell"], [role="checkbox"]')).filter(isVisible);
                if(tiles.length === 0){
                    tiles = Array.from(document.querySelectorAll('table td')).filter(isVisible);
                }
                var clicked = 0;
                targetIndices.forEach(function(idx){
                    var el = tiles[idx - 1];
                    if(el){ smartClick(el); clicked++; }
                });
                var verifyBtn = Array.from(document.querySelectorAll('button, div[role="button"], input[type="submit"]')).find(function(b){
                    return isVisible(b) && /^(Verify|Next|Skip|Continue|Submit|Xác minh|Tiếp)$/i.test((b.innerText||b.value||'').trim());
                });
                if(verifyBtn) smartClick(verifyBtn);
                return clicked > 0;
            })();
        """.trimIndent()
    }

    fun buildTriggerSelfieUploadJs(): String = """
        (function(){
            $JS_HELPERS
            var fileInp = document.querySelector('input[type="file"]');
            var uploadBtn = Array.from(document.querySelectorAll('a, button, div[role="button"], span[role="button"], label, input[type="button"]')).find(function(el){
                if(!isVisible(el)) return false;
                var t = ((el.innerText || el.textContent || el.value || el.getAttribute('aria-label') || '') + '').replace(/\s+/g, ' ').trim();
                return t.length > 0 && t.length <= 60 && /upload\s*(a\s*|an\s*)?(photo|image|selfie|id)|choose\s*(a\s*)?(file|photo)|take\s*(a\s*)?selfie|add\s*photo|tải\s*ảnh|chọn\s*ảnh|chọn\s*tệp/i.test(t);
            });
            if(uploadBtn){
                smartClick(uploadBtn);
                return true;
            }
            if(fileInp){
                try { fileInp.click(); return true; } catch(_e){}
            }
            return false;
        })();
    """.trimIndent()

    fun buildHas282FileAttachedJs(): String = """
        (function(){
            try {
                var inps = Array.from(document.querySelectorAll('input[type="file"]'));
                var hasFiles = inps.some(function(f){ return f && f.files && f.files.length > 0; });
                if(hasFiles) return true;
                var hasPreviewImg = Array.from(document.querySelectorAll('img')).some(function(img){
                    if(!img) return false;
                    var src = String(img.src || '');
                    var alt = String(img.alt || '');
                    var r = img.getBoundingClientRect ? img.getBoundingClientRect() : null;
                    var bigEnough = r && r.width >= 48 && r.height >= 48;
                    return bigEnough && (/^blob:|^data:image\/|scontent|fbcdn/i.test(src)) && !/logo|icon|captcha/i.test(src + ' ' + alt);
                });
                return hasPreviewImg;
            } catch(e) {
                return false;
            }
        })();
    """.trimIndent()

    fun buildClickUploadImage282Js(): String = """
        (function(){
            try {
                $JS_HELPERS
                function btnLabel(el){
                    return ((el.innerText || el.textContent || el.value || el.getAttribute('aria-label') || '') + '').replace(/\s+/g, ' ').trim();
                }
                var excludedRegex = /\b(submit|send|continue|next|back|go back|cancel|close|dismiss|find my account|find your account|gửi|tiếp tục|tiếp|quay lại|hủy)\b/i;
                var strongRegex = /^(upload\s*(an?\s*)?(image|photo|selfie)|tải\s*ảnh(\s*lên)?|choose\s*(a\s*)?(photo|file)|add\s*photo)$/i;
                var broadRegex = /upload\s*(an?\s*)?(image|photo|selfie|id)|choose\s*(a\s*)?(file|photo)|take\s*(a\s*)?selfie|add\s*photo|tải\s*ảnh|chọn\s*ảnh|chọn\s*tệp/i;
                var nodes = Array.from(document.querySelectorAll('button, a, [role="button"], [role="link"], label, input[type="button"], input[type="submit"], div[tabindex], span[tabindex], div[aria-label], span[aria-label]')).filter(function(el){
                    if(!isVisible(el) || isDisabledEl(el) || isBackOrDismissControl(el)) return false;
                    var t = btnLabel(el);
                    return t.length > 0 && t.length <= 60 && !excludedRegex.test(t);
                });
                var target = nodes.find(function(el){ return strongRegex.test(btnLabel(el)); })
                    || nodes.find(function(el){ return broadRegex.test(btnLabel(el)); });
                if(!target){
                    var leaves = Array.from(document.querySelectorAll('span, div, p')).filter(function(el){
                        if(!isVisible(el) || (el.children && el.children.length > 2)) return false;
                        var t = btnLabel(el);
                        return t.length > 0 && t.length <= 48 && broadRegex.test(t) && !excludedRegex.test(t);
                    });
                    for(var i = 0; i < leaves.length; i++){
                        var parentBtn = leaves[i].closest('a, button, [role="button"], [role="link"], label, [tabindex]') || leaves[i];
                        if(parentBtn && isVisible(parentBtn) && !isDisabledEl(parentBtn) && !isBackOrDismissControl(parentBtn)){
                            target = parentBtn;
                            break;
                        }
                    }
                }
                if(target){
                    var lbl = btnLabel(target) || 'Upload image';
                    try { target.scrollIntoView({ behavior: 'auto', block: 'center' }); } catch(_e){}
                    smartClick(target);
                    return JSON.stringify({ clicked: true, label: lbl });
                }
                return JSON.stringify({ clicked: false, label: '' });
            } catch(e) {
                return JSON.stringify({ clicked: false, label: '' });
            }
        })();
    """.trimIndent()

    fun buildClickSubmit282Js(): String = """
        (function(){
            try {
                $JS_HELPERS
                function btnLabel(el){
                    return ((el.innerText || el.textContent || el.value || el.getAttribute('aria-label') || '') + '').replace(/\s+/g, ' ').trim();
                }
                var uploadOrBackRegex = /upload\s*(an?\s*)?(image|photo|selfie|id)|choose\s*(a\s*)?(file|photo)|take\s*(a\s*)?selfie|add\s*photo|tải\s*ảnh|chọn\s*ảnh|chọn\s*tệp|back|go back|cancel|close|dismiss|quay lại|hủy/i;
                var tier1Regex = /^(submit|gửi)$/i;
                var tier2Regex = /^(send|confirm|continue|next|appeal|request review|done|xác nhận|tiếp tục|tiếp|hoàn tất)$/i;
                var candidates = Array.from(document.querySelectorAll('button, [role="button"], input[type="submit"], input[type="button"], a[role="button"], div[tabindex], span[tabindex], div[aria-label], span[aria-label]')).filter(function(el){
                    if(!isVisible(el) || isBackOrDismissControl(el)) return false;
                    var t = btnLabel(el);
                    if(!t && el.tagName !== 'BUTTON' && el.tagName !== 'INPUT') return false;
                    return !uploadOrBackRegex.test(t);
                });
                function pickCandidate(allowDisabled){
                    var pool = candidates.filter(function(el){ return allowDisabled || !isDisabledEl(el); });
                    var c1 = pool.find(function(el){ return tier1Regex.test(btnLabel(el)); });
                    if(c1) return c1;
                    var c2 = pool.find(function(el){ return tier2Regex.test(btnLabel(el)); });
                    if(c2) return c2;
                    return pool.find(function(el){
                        return (el.tagName === 'BUTTON' && el.type === 'submit') || (el.tagName === 'INPUT' && el.type === 'submit');
                    }) || null;
                }
                var enabledBtn = pickCandidate(false);
                if(!enabledBtn){
                    var leaves = Array.from(document.querySelectorAll('span, div, p')).filter(function(el){
                        if(!isVisible(el) || (el.children && el.children.length > 2)) return false;
                        var t = btnLabel(el);
                        return t.length > 0 && t.length <= 36 && (tier1Regex.test(t) || tier2Regex.test(t)) && !uploadOrBackRegex.test(t);
                    });
                    for(var i = 0; i < leaves.length; i++){
                        var parentBtn = leaves[i].closest('a, button, [role="button"], [role="link"], [tabindex]') || leaves[i];
                        if(parentBtn && isVisible(parentBtn) && !isDisabledEl(parentBtn) && !isBackOrDismissControl(parentBtn)){
                            enabledBtn = parentBtn;
                            break;
                        }
                    }
                }
                if(enabledBtn){
                    var lbl = btnLabel(enabledBtn) || 'Submit';
                    try { enabledBtn.scrollIntoView({ behavior: 'auto', block: 'center' }); } catch(_e){}
                    smartClick(enabledBtn);
                    return JSON.stringify({ clicked: true, foundDisabled: false, label: lbl });
                }
                var disabledBtn = pickCandidate(true);
                if(disabledBtn){
                    return JSON.stringify({ clicked: false, foundDisabled: true, label: btnLabel(disabledBtn) || 'Submit' });
                }
                try { window.scrollBy(0, 320); } catch(_e){}
                return JSON.stringify({ clicked: false, foundDisabled: false, label: '' });
            } catch(e) {
                return JSON.stringify({ clicked: false, foundDisabled: false, label: '' });
            }
        })();
    """.trimIndent()

    fun buildAutoStepJs(
        persona: IsolatedAiPersona,
        agentConfig: CustomAiAgentConfig = CustomAiAgentConfig()
    ): String {
        val qFirst = JSONObject.quote(persona.firstName)
        val qLast = JSONObject.quote(persona.lastName)
        val qFull = JSONObject.quote(persona.fullName)
        val qEmail = JSONObject.quote(persona.email)
        val qPass = JSONObject.quote(persona.password)
        val qGender = JSONObject.quote(persona.gender)
        val m = persona.dobMonth
        val d = persona.dobDay
        val y = persona.dobYear
        val age = (currentCalendarYear() - persona.dobYear).coerceIn(18, 80)

        val allowPersona = if (agentConfig.canAutoFillPersona) "true" else "false"
        val allowOtp = if (agentConfig.canAutoFillOtp) "true" else "false"
        val allowCaptcha = if (agentConfig.canSolveCaptcha) "true" else "false"
        val allow282 = if (agentConfig.canHandleCheckpoint282) "true" else "false"
        val allowTap = if (agentConfig.canAutoTapAndDrag) "true" else "false"
        val allowSubmit = if (agentConfig.autoSubmitForms) "true" else "false"

        return """
            (function(){
                try {
                    document.cookie = 'locale=en_US; path=/; domain=.facebook.com; max-age=31536000';
                    $JS_HELPERS

                    var ALLOW_PERSONA = $allowPersona;
                    var ALLOW_OTP = $allowOtp;
                    var ALLOW_CAPTCHA = $allowCaptcha;
                    var ALLOW_282 = $allow282;
                    var ALLOW_TAP = $allowTap;
                    var ALLOW_SUBMIT = $allowSubmit;

                    function elementLabel(el){
                        return ((el.innerText || el.textContent || el.value || el.getAttribute('aria-label') || '') + '').replace(/\s+/g, ' ').trim();
                    }
                    var BLOCKED_RECOVERY_REGEX = /\b(find my account|find your account|find account|already have an account|i already have an account|log into another account|forgot(?:ten)? password|forgot account|tìm tài khoản|đã có tài khoản|quên mật khẩu)\b/i;
                    function isBlockedAccountRecoveryTarget(el){
                        if(!el) return false;
                        var txt = elementLabel(el);
                        var aria = (el.getAttribute && el.getAttribute('aria-label') || '');
                        var href = (el.getAttribute && el.getAttribute('href') || '');
                        return BLOCKED_RECOVERY_REGEX.test(txt) || BLOCKED_RECOVERY_REGEX.test(aria) || /\/login\/identify|\/recover\//i.test(href);
                    }
                    function findClickableRaw(regex, allowDisabled){
                        var nodes = Array.from(document.querySelectorAll('a, button, [role="button"], input[type="submit"], input[type="button"], [role="link"], div[tabindex="0"], span[tabindex="0"], div[aria-label], span[aria-label]'));
                        var matched = nodes.filter(function(el){
                            if(!isVisible(el)) return false;
                            if(!allowDisabled && isDisabledEl(el)) return false;
                            if(isBlockedAccountRecoveryTarget(el) || isBackOrDismissControl(el)) return false;
                            var txt = elementLabel(el);
                            return txt.length > 0 && txt.length <= 80 && regex.test(txt);
                        });
                        if(matched.length > 0){
                            matched.sort(function(a, b){
                                return elementLabel(a).length - elementLabel(b).length;
                            });
                            return matched[0];
                        }
                        var leaves = Array.from(document.querySelectorAll('span, div, p, a')).filter(function(el){
                            if(!isVisible(el)) return false;
                            if(el.children && el.children.length > 2) return false;
                            var txt = elementLabel(el);
                            return txt.length > 0 && txt.length <= 48 && regex.test(txt);
                        });
                        for(var i = 0; i < leaves.length; i++){
                            var parentBtn = leaves[i].closest('a, button, [role="button"], [role="link"], [tabindex]');
                            var candidate = (parentBtn && isVisible(parentBtn)) ? parentBtn : leaves[i];
                            if(isBlockedAccountRecoveryTarget(candidate) || isBackOrDismissControl(candidate)) continue;
                            if(!allowDisabled && isDisabledEl(candidate)) continue;
                            return candidate;
                        }
                        return null;
                    }
                    function findClickable(regex){
                        return findClickableRaw(regex, false);
                    }
                    function clickNextButton(){
                        if(!ALLOW_TAP || !ALLOW_SUBMIT) return false;
                        try { window.scrollBy(0, 260); } catch(_e){}
                        var btn = findClickable(/^(Next|Continue|Sign Up|I agree|Agree|Confirm|Send code|Submit|Create account|Tiếp|Tiếp theo|Tiếp tục|Đăng ký|Tôi đồng ý|Đồng ý|Xác nhận|Gửi mã)$/i)
                            || Array.from(document.querySelectorAll('button[name="websubmit"], button[type="submit"], input[type="submit"]')).find(function(el){ return isVisible(el) && !isDisabledEl(el) && !isBlockedAccountRecoveryTarget(el) && !isBackOrDismissControl(el); });
                        if(btn && isVisible(btn) && !isDisabledEl(btn) && !isBlockedAccountRecoveryTarget(btn) && !isBackOrDismissControl(btn)){
                            smartClick(btn);
                            return true;
                        }
                        return false;
                    }
                    function inputHint(i){
                        var parentLbl = (i.closest && i.closest('label') ? i.closest('label').innerText : '') || '';
                        var labelledById = i.getAttribute ? (i.getAttribute('aria-labelledby') || '') : '';
                        var labelledByEl = labelledById ? document.getElementById(labelledById) : null;
                        var labelledByTxt = labelledByEl ? (labelledByEl.innerText || labelledByEl.textContent || '') : '';
                        return ((i.name||'') + ' ' + (i.id||'') + ' ' + (i.getAttribute('aria-label')||'') + ' ' + (i.placeholder||'') + ' ' + (i.autocomplete||'') + ' ' + parentLbl + ' ' + labelledByTxt).toLowerCase();
                    }
                    function scrollDownPage(){
                        try { window.scrollBy(0, 460); } catch(_e){}
                        try {
                            var scrollers = Array.from(document.querySelectorAll('div, main, section')).filter(function(el){
                                return el.scrollHeight > el.clientHeight + 40;
                            });
                            scrollers.forEach(function(s){ s.scrollTop = (s.scrollTop || 0) + 460; });
                        } catch(_e){}
                    }

                    var pageText = ((document.body && document.body.innerText) ? document.body.innerText : '').toLowerCase();
                    var pathname = (window.location && window.location.pathname ? window.location.pathname : '').toLowerCase();
                    var visibleInputs = Array.from(document.querySelectorAll('input, select, textarea')).filter(isVisible);
                    var visibleSelects = visibleInputs.filter(function(i){ return i.tagName === 'SELECT'; });

                    // Precompute active registration-step and login-screen signals
                    var hasLoginInput = visibleInputs.some(function(i){ return i.name === 'email' || i.name === 'pass'; });
                    var hasVisiblePasswordInput = visibleInputs.some(function(i){ return i.type === 'password'; });
                    var hasFormStepText = /what.?s your name|enter your name|full name|what.?s your birthday|when.?s your birthday|date of birth|what.?s your gender|select your pronoun|what.?s your mobile|enter.*mobile|what.?s your email|enter your email|enter an email|create a password|choose a password|new password|agree to facebook|terms and conditions|terms of service|privacy policy|agree to all|save your login|confirmation code|enter the code|enter the \d+-digit|mã xác nhận|tên bạn là gì|sinh nhật|ngày sinh|giới tính|điều khoản/.test(pageText);
                    var hasRegUiControls = visibleInputs.some(function(i){
                        return i.type !== 'hidden' && (!hasLoginInput || hasFormStepText);
                    }) || Array.from(document.querySelectorAll('[role="radio"], [role="switch"], [role="checkbox"], [role="combobox"]')).some(isVisible);
                    var isSplashOnlyUi = !hasLoginInput && !hasRegUiControls && !hasFormStepText
                        && /join facebook|create a facebook account|create an account to connect|get started|tham gia facebook|tạo tài khoản facebook/i.test(pageText);
                    var isActiveRegStep = (!isSplashOnlyUi && /\/reg|\/r\.php|create_account|signup|\/nt\/screen|\/consent|\/confirm|confirmemail|save-device|\/checkpoint/.test(pathname))
                        || hasFormStepText;
                    var hasExplicitRegSignal = isActiveRegStep || visibleInputs.some(function(i){
                        return /first|last|surname|given-name|family-name|fullname|full name|birthday|birth|dob|month|day|year|reg_email|contactpoint|reg_passwd|new-password|conf_code|approvals_code|one-time-code|tên|họ|sinh|mật khẩu/i.test(inputHint(i));
                    });
                    var createLink = Array.from(document.querySelectorAll('a[href*="/reg"], a[href*="create_account"], [data-testid*="open-registration"], [data-sigil*="signup"], [aria-label*="Create new account" i], [aria-label*="Tạo tài khoản mới" i]')).find(function(el){ return isSplashButtonActiveAndVisible(el); })
                        || (function(){
                            var cb = findClickable(/^(?:Create new account|Create New Account|Create new Facebook account|Create account|Tạo tài khoản mới)$/i)
                                || findClickable(/Create new account|Create new Facebook account|Tạo tài khoản mới/i);
                            return (cb && isSplashButtonActiveAndVisible(cb)) ? cb : null;
                        })();
                    var hasLoginUi = !hasExplicitRegSignal && !hasRegUiControls && (
                        (/(?:log\s*in|đăng nhập)/.test(pageText) && /(?:forgot(?:ten)?\s*password|forgot\s*account|find\s*your\s*account|quên mật khẩu|tìm tài khoản)/.test(pageText))
                        || (hasLoginInput && !/already have an account/.test(pageText))
                    );

                    // 0. Cookie consent dialog if present
                    var cookieBtn = findClickable(/^(Allow all cookies|Accept all|Allow essential and optional cookies)$/i);
                    if(cookieBtn && ALLOW_TAP){
                        smartClick(cookieBtn);
                        return JSON.stringify({action:'COOKIE_ACCEPTED', stage:'TAP_DRAG', detail:'AI đã xác nhận thông báo cookie...'});
                    }

                    // 0b. Account creation / loading interstitial right after clicking I agree
                    if(visibleInputs.length === 0 && /creating your account|setting up your account|just a moment|almost done|đang tạo tài khoản|vui lòng đợi/.test(pageText)){
                        return JSON.stringify({action:'CREATING_ACCOUNT', stage:'PERSONA', detail:'Facebook đang khởi tạo tài khoản sau bước I agree — chờ chuyển sang màn hình OTP...'});
                    }

                    // 0c. "Incorrect password" popup/error right after pressing "I agree" -> tap "Try again" & refresh app for OTP
                    var pwdErrRegex = /incorrect password|password.*is incorrect|password you entered is incorrect|wrong password|mật khẩu không đúng|sai mật khẩu|mật khẩu không chính xác/i;
                    var incorrectPwdDialog = Array.from(document.querySelectorAll('[role="dialog"], [aria-modal="true"]')).find(function(dlg){
                        return isVisible(dlg) && pwdErrRegex.test((dlg.innerText || dlg.textContent || '').toLowerCase());
                    });
                    var hasIncorrectPwdError = !!incorrectPwdDialog || (!hasVisiblePasswordInput && pwdErrRegex.test(pageText));
                    if(hasIncorrectPwdError && (!hasLoginUi || !createLink || !!incorrectPwdDialog || /\/reg|\/consent|\/nt\/screen|\/confirm/.test(pathname))){
                        var tryAgainBtn = findClickable(/^(?:Try again|Try Again|Thử lại)$/i)
                            || findClickable(/Try again|Thử lại/i)
                            || (!createLink ? findClickable(/^(?:OK|Close|Dismiss|Đóng)$/i) : null);
                        if(tryAgainBtn && ALLOW_TAP){
                            smartClick(tryAgainBtn);
                            return JSON.stringify({
                                action:'INCORRECT_PWD_TRY_AGAIN',
                                stage:'OTP',
                                detail:'Phát hiện lỗi Incorrect password sau I agree — AI đang bấm "' + elementLabel(tryAgainBtn) + '" & làm mới app để điền OTP...'
                            });
                        }
                        if(!createLink){
                            return JSON.stringify({
                                action:'REFRESH_FOR_OTP',
                                stage:'OTP',
                                detail:'Phát hiện lỗi Incorrect password — AI đang làm mới app để chuyển sang điền OTP...'
                            });
                        }
                    }

                    // 0d. If stuck on standalone "Find your account" (/login/identify or /recover/), bounce cleanly back to registration
                    var isIdentifyOrRecoverPath = /\/login\/identify|\/recover\//i.test(pathname);
                    var isStandaloneFindAccountScreen = !isActiveRegStep && !hasRegUiControls && !hasExplicitRegSignal && !createLink
                        && (/find your account|find my account|enter your email or mobile number to search|tìm tài khoản của bạn/.test(pageText) && !/get started|bắt đầu/.test(pageText));
                    if(isIdentifyOrRecoverPath || isStandaloneFindAccountScreen){
                        return JSON.stringify({
                            action:'BACK_FROM_FIND_ACCOUNT',
                            stage:'TAP_DRAG',
                            detail:'Đang thoát trang Find account để quay lại màn hình đăng ký...'
                        });
                    }

                    // 1a. Detect Slider / Image / Text / Numeric CAPTCHA BEFORE OTP so security challenges are never misrouted to WAIT_OTP
                    // Strict rule: 6-digit/text CAPTCHA always emits MLKIT_AUTOFILL_CAPTCHA first (no AI Agent)
                    var hasExplicitSliderText = /slide to verify|drag the slider|drag the puzzle|kéo để xác minh|ghép hình|slide right/i.test(pageText)
                        || !!document.querySelector('[class*="slider" i][class*="captcha" i], [class*="puzzle" i], [id*="captcha" i] [role="slider"]');
                    var hasCaptchaImageEl = !!document.querySelector('img[src*="captcha" i], img[alt*="captcha" i], canvas[class*="captcha" i], [id*="captcha" i] img, [class*="captcha" i] img, [id*="captcha" i] canvas, [class*="captcha" i] canvas');
                    var hasCaptchaInputEl = !!document.querySelector('input[name*="captcha" i], input[id*="captcha" i], input[name*="security" i]');
                    var hasCaptchaHint = /confirm you.?re human|enter the text from the image|enter the characters|enter the numbers?|type the numbers?|enter the digits?|type the text|what number|security check|security code|captcha|not a robot|xác nhận bạn là người thật|nhập các ký tự|nhập các số|nhập dãy số|nhập 6 số|nhập số|mã bảo mật/.test(pageText)
                        || hasCaptchaImageEl
                        || hasCaptchaInputEl
                        || !!document.querySelector('iframe[src*="captcha" i], iframe[src*="recaptcha" i]');
                    var isExplicitEmailOrSmsOtp = /we sent a.*code|we sent an email|check your email|sent to .*@|confirmation code.*email|approvals_code|one-time-code|đã gửi mã|kiểm tra email/.test(pageText)
                        || !!document.querySelector('input[name="approvals_code"], input[name="conf_code"], input[autocomplete="one-time-code"]');
                    var captchaInp = (hasCaptchaHint && !isExplicitEmailOrSmsOtp && !hasExplicitSliderText) ? visibleInputs.find(function(i){
                        return ((i.type === 'text' || i.type === 'number' || i.type === 'tel' || !i.type) &&
                            !/search|email|pass/i.test((i.name||'') + ' ' + (i.type||''))) ||
                            /captcha|security|code|text|number|digit|numeric|type the text|ký tự|số|mã/i.test(inputHint(i) + ' ' + (i.getAttribute('inputmode')||''));
                    }) : null;
                    if(captchaInp && !captchaInp.value){
                        return JSON.stringify({
                            action:'MLKIT_AUTOFILL_CAPTCHA',
                            stage:'PERSONA',
                            detail:'Phát hiện CAPTCHA — bấm Hear this code nghe mã & AutoFill điền trực tiếp...'
                        });
                    }

                    var hasSliderOrPuzzleCaptcha = hasExplicitSliderText
                        || (!captchaInp && !!document.querySelector('iframe[src*="captcha" i], iframe[src*="recaptcha" i], iframe[src*="arkoselabs" i], iframe[src*="hcaptcha" i], iframe[src*="turnstile" i]'));
                    if(hasSliderOrPuzzleCaptcha){
                        if(!ALLOW_CAPTCHA){
                            return JSON.stringify({action:'PERMISSION_BLOCKED', stage:'CAPTCHA', detail:'Quyền Giải CAPTCHA đang TẮT tại AI Panel.'});
                        }
                        return JSON.stringify({
                            action:'NEED_VISION_CAPTCHA',
                            stage:'CAPTCHA',
                            detail:'Captcha Agent phát hiện thanh trượt / kéo thả CAPTCHA — đang bàn giao Vision & Gesture Agent...'
                        });
                    }

                    // 1b. Check if OTP confirmation screen
                    var otpInp = visibleInputs.find(function(i){
                        return /code|otp|approvals_code|conf_code|one-time-code|mã/.test(inputHint(i)) || i.name === 'n' || i.name === 'pin';
                    });
                    var singleOtpBoxes = visibleInputs.filter(function(i){
                        return i.tagName === 'INPUT' && (i.maxLength === 1 || i.getAttribute('maxlength') === '1') &&
                            (i.type === 'text' || i.type === 'tel' || i.type === 'number' || !i.type);
                    });
                    var isOtpScreenText = /confirmation code|verification code|enter code|enter the code|enter the \d+[- ]digit code|confirm your account|we sent a.*code|we sent an email|check your email|mã xác nhận|mã xác thực|nhập mã gồm|nhập mã của bạn|đã gửi mã/.test(pageText);
                    if(!otpInp && isOtpScreenText){
                        otpInp = visibleInputs.find(function(i){
                            return i.tagName === 'INPUT' &&
                                (i.type === 'number' || i.type === 'tel' || i.type === 'text' || !i.type) &&
                                !/email|pass|first|last|name|mobile|phone|search/.test(inputHint(i));
                        });
                    }
                    if((otpInp || (isOtpScreenText && visibleInputs.length > 0)) && (!hasCaptchaHint || isExplicitEmailOrSmsOtp)){
                        if(!ALLOW_OTP){
                            return JSON.stringify({action:'PERMISSION_BLOCKED', stage:'OTP', detail:'Quyền Tự điền OTP đang TẮT tại AI Panel — vui lòng nhập OTP thủ công.'});
                        }
                        var existingOtp = '';
                        if(singleOtpBoxes.length >= 4){
                            existingOtp = singleOtpBoxes.map(function(b){ return String(b.value || '').trim(); }).join('');
                        } else {
                            existingOtp = (otpInp && otpInp.value ? String(otpInp.value).trim() : '');
                        }
                        if(/^\d{5,8}$/.test(existingOtp)){
                            var submitted = clickNextButton();
                            return JSON.stringify({
                                action: submitted ? 'NEXT_STEP' : 'FILLED',
                                stage: 'OTP',
                                detail: submitted ? 'AI đã điền OTP (' + existingOtp + ') và đang bấm Xác nhận...' : 'AI đã điền OTP (' + existingOtp + ')...'
                            });
                        }
                        return JSON.stringify({action:'WAIT_OTP', stage:'OTP', detail:'AI đã tới bước nhập mã OTP cho ' + $qEmail});
                    }
                    if(isOtpScreenText && visibleInputs.length === 0 && ALLOW_TAP && ALLOW_SUBMIT){
                        var sendCodeBtn = findClickable(/^(Continue|Send code|Next|Tiếp tục|Gửi mã|Tiếp)$/i);
                        if(sendCodeBtn){
                            smartClick(sendCodeBtn);
                            return JSON.stringify({action:'NEXT_STEP', stage:'OTP', detail:'AI đang bấm "' + elementLabel(sendCodeBtn) + '" để nhận mã OTP...'});
                        }
                    }

                    var isCheckpoint282 = /\/checkpoint|\/login\/checkpoint|\/c\/|security\/?/.test(pathname)
                        || /we suspended your account|180 days|disagree with decision|confirm you.?re human|confirm you're human|enter the characters|security check|upload a selfie|upload a photo of yourself|take a selfie|tài khoản của bạn đã bị tạm khóa|180 ngày|xác nhận bạn là người thật|nhập các ký tự|bạn có.*ngày|xác minh danh tính/.test(pageText);
                    if(isCheckpoint282){
                        if(!ALLOW_282){
                            return JSON.stringify({action:'PERMISSION_BLOCKED', stage:'CHECKPOINT_282', detail:'Quyền Xử lý Checkpoint 282 đang TẮT tại AI Panel.'});
                        }
                        var allFileInps = Array.from(document.querySelectorAll('input[type="file"]'));
                        var emptyFileInp = allFileInps.find(function(f){ return !f.files || f.files.length === 0; });
                        var hasUploadBtn = findClickable(/Upload\s*(a\s*|an\s*)?(photo|image|selfie|id)|Choose\s*(a\s*)?(file|photo)|Take\s*(a\s*)?selfie|Add photo|Tải ảnh|Chọn ảnh|Chọn tệp/i);
                        var isSelfieText = /upload a selfie|upload a photo|upload an image|upload image|photo of yourself|take a selfie|clear photo of your face|ảnh chụp chân dung|tải ảnh của bạn|tải ảnh lên/i.test(pageText);
                        var is282SubmittedReview = /we received your information|you submitted an appeal|we.?re reviewing your info|check back here for the result|usually takes us just over a day|đã nhận được thông tin|bạn đã gửi kháng nghị|chúng tôi đang xem xét thông tin/i.test(pageText) && !hasUploadBtn;
                        if(is282SubmittedReview){
                            return JSON.stringify({
                                action:'CHECKPOINT_282_COMPLETED',
                                stage:'CHECKPOINT_282',
                                detail:'Đã hoàn tất gửi xác minh 282 — AI tự động dừng.'
                            });
                        }
                        if((emptyFileInp && isSelfieText) || (hasUploadBtn && (isSelfieText || allFileInps.length > 0 || /upload\s*(an?\s*)?(image|photo|selfie)|tải ảnh/i.test(elementLabel(hasUploadBtn))))){
                            return JSON.stringify({
                                action:'NEED_SELFIE_UPLOAD',
                                stage:'CHECKPOINT_282',
                                detail:'Phát hiện Checkpoint 282 yêu cầu Selfie — đang tải ảnh, bấm Upload image 2 lần & Submit...'
                            });
                        }

                        if(ALLOW_TAP && ALLOW_SUBMIT){
                            var appealBtn = findClickable(/^(Continue|Next|Confirm|Submit|Send|Appeal|Disagree with decision|Request review|Get started|Get Started|Tiếp tục|Gửi|Xác nhận|Khiếu nại|Không đồng ý|Yêu cầu xem xét|Bắt đầu)$/i)
                                || Array.from(document.querySelectorAll('button[type="submit"], input[type="submit"]')).find(isVisible);
                            if(appealBtn){
                                smartClick(appealBtn);
                                return JSON.stringify({
                                    action:'NEXT_STEP',
                                    stage:'CHECKPOINT_282',
                                    detail:'Checkpoint 282: AI đang bấm "' + elementLabel(appealBtn) + '" để tiếp tục...'
                                });
                            }
                        }
                    }

                    // 1d. Post-OTP onboarding & clean logged-in session completion (avoid hammering brand-new accounts)
                    var hasLoggedInUserCookie = /(?:^|;\s*)c_user=\d{6,}/.test(document.cookie || '');
                    var hasLoggedInFeedUi = !hasLoginInput && !hasLoginUi && !createLink
                        && !!document.querySelector('[aria-label*="What\'s on your mind" i], [aria-label*="Create a post" i], [aria-label*="News Feed" i], [aria-label*="Notifications" i], [aria-label*="Friend requests" i], a[href*="/profile.php"], a[href*="/notifications"], [data-sigil*="feed"]');
                    var isRegOrVerifyUrl = /\/reg\b|\/r\.php|create_account|signup|\/confirm|confirmemail|\/consent|\/checkpoint|\/login\/checkpoint|\/recover|\/login\/identify/i.test(pathname);
                    var hasSignupFormFields = visibleInputs.some(function(i){
                        return i.type === 'password' || i.type === 'email' || /first|last|surname|birthday|birth|dob|sex|gender|reg_email|reg_passwd|conf_code|approvals_code|one-time-code|captcha/i.test(inputHint(i));
                    });
                    var isOnboardingNux = /\/save-device|\/nux|\/welcome|\/getting_started|\/onboarding/i.test(pathname)
                        || /save your login info|save login info|turn on notifications|add a profile picture|add a photo|find your friends|get started with contacts|welcome to facebook|lưu thông tin đăng nhập|bật thông báo|thêm ảnh đại diện/i.test(pageText);
                    if((hasLoggedInUserCookie || hasLoggedInFeedUi) && !isRegOrVerifyUrl && !isOtpScreenText && !isCheckpoint282 && !hasSignupFormFields && !isSplashOnlyUi){
                        if(isOnboardingNux && ALLOW_TAP && ALLOW_SUBMIT){
                            var nuxBtn = findClickable(/^(Save|Save info|Save your login info|Not now|Skip|Use Data|No thanks|Continue|Next|OK|Allow|Lưu|Lưu thông tin|Lúc khác|Bỏ qua|Không, cảm ơn|Tiếp tục|Tiếp)$/i);
                            if(nuxBtn){
                                smartClick(nuxBtn);
                                return JSON.stringify({
                                    action:'NEXT_STEP',
                                    stage:'TAP_DRAG',
                                    detail:'AI đang hoàn tất bước chào mừng "' + elementLabel(nuxBtn) + '"...'
                                });
                            }
                        }
                        return JSON.stringify({
                            action:'ACCOUNT_CREATED_SUCCESS',
                            stage:'PERSONA',
                            detail:'Đăng ký thành công — đang ổn định phiên tài khoản mới...'
                        });
                    }

                    // 2. Join Facebook / Get started splash screen BEFORE login/createLink ONLY when not on an active reg form
                    var getStartedBtn = Array.from(document.querySelectorAll('[aria-label="Get started" i], [aria-label="Get Started" i], [aria-label*="Get started" i], [aria-label*="Bắt đầu" i]')).find(function(el){
                        return isSplashButtonActiveAndVisible(el) && !isBlockedAccountRecoveryTarget(el);
                    }) || (function(){
                        var gb = findClickable(/^(?:Get started|Get Started|Bắt đầu)$/i) || findClickable(/^(?:Get started|Bắt đầu)\b/i);
                        return (gb && isSplashButtonActiveAndVisible(gb)) ? gb : null;
                    })();
                    var isJoinSplashScreen = !hasExplicitRegSignal && !hasRegUiControls && !hasLoginInput
                        && /join facebook|create a facebook account|create an account to connect|get started|tham gia facebook|tạo tài khoản facebook/i.test(pageText);

                    if(getStartedBtn && isJoinSplashScreen && ALLOW_TAP){
                        smartClick(getStartedBtn);
                        return JSON.stringify({action:'CLICKED_GET_STARTED', stage:'TAP_DRAG', detail:'AI đã bấm nút "Get Started" (không chọn Find my account)...'});
                    }

                    // 2b. Login / Landing screen check -> Click "Create new account" (or "Get started")
                    if(!hasExplicitRegSignal && !hasRegUiControls && (createLink || visibleInputs.length === 0 || hasLoginUi)){
                        if(createLink && ALLOW_TAP){
                            smartClick(createLink);
                            return JSON.stringify({action:'CLICKED_CREATE', stage:'TAP_DRAG', detail:'AI đã bấm nút "Create new account"...'});
                        }
                        if(getStartedBtn && !hasLoginInput && ALLOW_TAP){
                            smartClick(getStartedBtn);
                            return JSON.stringify({action:'CLICKED_GET_STARTED', stage:'TAP_DRAG', detail:'AI đã bấm nút "Get Started" (không chọn Find my account)...'});
                        }
                        if(hasLoginUi){
                            scrollDownPage();
                            return JSON.stringify({action:'SCROLLING_FOR_CREATE', stage:'TAP_DRAG', detail:'AI đang cuộn xuống tìm nút "Create new account"...'});
                        }
                    }

                    // 3. Get started splash fallback (only when truly no active reg form/inputs exist)
                    if(getStartedBtn && !hasExplicitRegSignal && !hasRegUiControls && visibleInputs.length === 0 && !hasLoginInput && ALLOW_TAP){
                        smartClick(getStartedBtn);
                        return JSON.stringify({action:'CLICKED_GET_STARTED', stage:'TAP_DRAG', detail:'AI đã bấm nút "Get Started" (không chọn Find my account)...'});
                    }

                    // 4. Mobile number screen -> default to Email registration first before filling contact point
                    var hasVisibleEmailInp = visibleInputs.some(function(i){ return i.type === 'email'; });
                    var isAskingMobileScreen = !hasVisibleEmailInp
                        && /what.?s your mobile|enter.*mobile number|mobile number where|phone number|nhập số di động|số điện thoại của bạn/.test(pageText)
                        && !/what.?s your email|enter your email|enter an email|địa chỉ email của bạn/.test(pageText);
                    var useEmailBtn = findClickable(/Sign up with e-?mail|Use e-?mail|Use your e-?mail|Continue with e-?mail|Register with e-?mail|E-?mail instead|Đăng ký bằng (?:địa chỉ )?e-?mail|Dùng (?:địa chỉ )?e-?mail|Sử dụng (?:địa chỉ )?e-?mail/i);
                    if(useEmailBtn && !/mobile|phone|số điện thoại/i.test(elementLabel(useEmailBtn)) && ALLOW_TAP){
                        smartClick(useEmailBtn);
                        return JSON.stringify({action:'SWITCH_TO_EMAIL', stage:'PERSONA', detail:'AI đang chuyển sang mặc định đăng ký bằng Email...'});
                    }

                    var filledLabels = [];

                    if(ALLOW_PERSONA){
                        // 5. Name fields
                        var firstInp = visibleInputs.find(function(i){ return /first|tên|given-name/.test(inputHint(i)); });
                        var lastInp = visibleInputs.find(function(i){ return /last|surname|họ|family-name/.test(inputHint(i)); });
                        var fullInp = visibleInputs.find(function(i){ return /fullname|full name|họ và tên/.test(inputHint(i)); });
                        if(!firstInp && !lastInp && !fullInp && /what.?s your name|enter your name|tên bạn là gì/.test(pageText)){
                            var textInps = visibleInputs.filter(function(i){ return i.tagName === 'INPUT' && (i.type === 'text' || !i.type); });
                            if(textInps.length >= 2){
                                firstInp = textInps[0];
                                lastInp = textInps[1];
                            } else if(textInps.length === 1){
                                if(/full|your name|họ tên|họ và tên/.test(inputHint(textInps[0]))){
                                    fullInp = textInps[0];
                                } else {
                                    firstInp = textInps[0];
                                }
                            }
                        }
                        if(firstInp && !firstInp.value){
                            setNative(firstInp, $qFirst);
                            filledLabels.push('Tên');
                        }
                        if(lastInp && !lastInp.value){
                            setNative(lastInp, $qLast);
                            filledLabels.push('Họ');
                        }
                        if(fullInp && !fullInp.value){
                            setNative(fullInp, $qFull);
                            filledLabels.push('Họ tên');
                        }

                        // 6. Birthday / Age fields (Supports dropdown selects, date inputs, mm/dd/yyyy text inputs, and split M/D/Y boxes)
                        var bMonth = document.querySelector('select[name="birthday_month"], #month');
                        var bDay = document.querySelector('select[name="birthday_day"], #day');
                        var bYear = document.querySelector('select[name="birthday_year"], #year');
                        var isBirthdayPage = /what.?s your birthday|when.?s your birthday|date of birth|birthday|sinh nhật|ngày sinh/.test(pageText);
                        if(isBirthdayPage && (!bMonth || !bDay || !bYear)){
                            var visSelects = visibleInputs.filter(function(i){ return i.tagName === 'SELECT'; });
                            if(!bMonth) bMonth = visSelects.find(function(s){ return /month|tháng/.test(inputHint(s)) || (s.options && s.options.length >= 12 && s.options.length <= 14); }) || null;
                            if(!bDay) bDay = visSelects.find(function(s){ return s !== bMonth && (/day|ngày/.test(inputHint(s)) || (s.options && s.options.length >= 28 && s.options.length <= 33)); }) || null;
                            if(!bYear) bYear = visSelects.find(function(s){ return s !== bMonth && s !== bDay && (/year|năm/.test(inputHint(s)) || (s.options && s.options.length >= 40)); }) || null;
                        }
                        var dobTouched = false;
                        if(bMonth && isVisible(bMonth) && String(bMonth.value) !== String($m)){ setNative(bMonth, String($m)); dobTouched = true; }
                        if(bDay && isVisible(bDay) && String(bDay.value) !== String($d)){ setNative(bDay, String($d)); dobTouched = true; }
                        if(bYear && isVisible(bYear) && String(bYear.value) !== String($y)){ setNative(bYear, String($y)); dobTouched = true; }

                        var bDate = visibleInputs.find(function(i){ return i.type === 'date'; });
                        if(bDate){
                            var curYear = parseInt((bDate.value || '').slice(0, 4), 10);
                            if(!bDate.value || isNaN(curYear) || curYear >= 2015){
                                var iso = String($y) + '-' + String($m).padStart(2,'0') + '-' + String($d).padStart(2,'0');
                                setNative(bDate, iso);
                                dobTouched = true;
                            }
                        }

                        var mmStr = String($m).padStart(2,'0');
                        var ddStr = String($d).padStart(2,'0');
                        var yyyyStr = String($y);
                        var formattedDobMmDd = mmStr + '/' + ddStr + '/' + yyyyStr;
                        var formattedDobDdMm = ddStr + '/' + mmStr + '/' + yyyyStr;
                        var bTextInp = visibleInputs.find(function(i){
                            return i.tagName === 'INPUT' && (i.type === 'text' || i.type === 'tel' || !i.type) &&
                                /birthday|birth|dob|ngày sinh|dd\/mm\/yyyy|mm\/dd\/yyyy|mmddyyyy|ddmmyyyy|format/i.test(inputHint(i));
                        });
                        if(!bTextInp && isBirthdayPage && (!bMonth || !isVisible(bMonth)) && !bDate){
                            var candidateDobInputs = visibleInputs.filter(function(i){
                                return i.tagName === 'INPUT' && (i.type === 'text' || i.type === 'tel' || i.type === 'number' || !i.type);
                            });
                            if(candidateDobInputs.length === 1){
                                bTextInp = candidateDobInputs[0];
                            } else if(candidateDobInputs.length >= 3){
                                var mBox = candidateDobInputs.find(function(i){ return /month|tháng|\bmm\b/i.test(inputHint(i)); }) || candidateDobInputs[0];
                                var dBox = candidateDobInputs.find(function(i){ return /day|ngày|\bdd\b/i.test(inputHint(i)); }) || candidateDobInputs[1];
                                var yBox = candidateDobInputs.find(function(i){ return /year|năm|yyyy/i.test(inputHint(i)); }) || candidateDobInputs[2];
                                if(mBox && !mBox.value){ setNative(mBox, mmStr); dobTouched = true; }
                                if(dBox && !dBox.value){ setNative(dBox, ddStr); dobTouched = true; }
                                if(yBox && !yBox.value){ setNative(yBox, yyyyStr); dobTouched = true; }
                            }
                        }
                        if(bTextInp && (!bTextInp.value || /(?:202[0-9]|201[5-9]|0\s*year)/i.test(String(bTextInp.value)))){
                            var dobHint = inputHint(bTextInp);
                            var useDdMm = /dd\s*\/\s*mm|ddmmyyyy|ngày\s*\/\s*tháng/i.test(dobHint);
                            setNative(bTextInp, useDdMm ? formattedDobDdMm : formattedDobMmDd);
                            dobTouched = true;
                        }
                        var ageInp = visibleInputs.find(function(i){ return /\bage\b|tuổi/.test(inputHint(i)); });
                        if(ageInp && !ageInp.value){
                            setNative(ageInp, String($age));
                            dobTouched = true;
                        }
                        if(dobTouched){
                            filledLabels.push('Birthday (' + formattedDobMmDd + ')');
                        }

                        // 6.5 "Select your pronoun" modal / bottom sheet (She / He / They)
                        var hasPronounSheet = /select your pronoun|your pronoun is visible|chọn danh xưng|chọn đại từ|đại từ của bạn/i.test(pageText)
                            || (/wish her a happy birthday/i.test(pageText) && /wish him a happy birthday/i.test(pageText));
                        if(hasPronounSheet && ALLOW_TAP){
                            function isSinglePronounCandidate(txt){
                                if(!txt || txt.length > 110) return false;
                                if(/select your pronoun|visible to everyone|chọn danh xưng|chọn đại từ/i.test(txt)) return false;
                                var subCount = (/wish her/i.test(txt) ? 1 : 0) + (/wish him/i.test(txt) ? 1 : 0) + (/wish them/i.test(txt) ? 1 : 0);
                                var wordCount = (/\bshe\b/i.test(txt) ? 1 : 0) + (/\bhe\b/i.test(txt) ? 1 : 0) + (/\bthey\b/i.test(txt) ? 1 : 0);
                                return subCount <= 1 && wordCount <= 1;
                            }
                            function findPronounRow(titleRegex, subRegex){
                                var scopeRoots = Array.from(document.querySelectorAll('[role="dialog"], [aria-modal="true"], [role="presentation"]')).filter(isVisible);
                                var root = scopeRoots.length > 0 ? scopeRoots[scopeRoots.length - 1] : document;
                                var containers = Array.from(root.querySelectorAll('[role="button"], [role="option"], [role="menuitem"], [role="menuitemradio"], [role="radio"], [role="listitem"], button, li, label, a, [tabindex]')).filter(function(el){
                                    if(!isVisible(el) || isDisabledEl(el)) return false;
                                    var t = elementLabel(el);
                                    return isSinglePronounCandidate(t) && (subRegex.test(t) || titleRegex.test(t));
                                });
                                if(containers.length > 0){
                                    containers.sort(function(a, b){
                                        var ta = elementLabel(a), tb = elementLabel(b);
                                        var aSub = subRegex.test(ta) ? 0 : 1;
                                        var bSub = subRegex.test(tb) ? 0 : 1;
                                        if(aSub !== bSub) return aSub - bSub;
                                        return ta.length - tb.length;
                                    });
                                    return containers[0];
                                }
                                var leaves = Array.from(root.querySelectorAll('span, div, p')).filter(function(el){
                                    if(!isVisible(el)) return false;
                                    var t = elementLabel(el);
                                    return t.length > 0 && t.length <= 70 && isSinglePronounCandidate(t) && (subRegex.test(t) || titleRegex.test(t));
                                });
                                for(var k = 0; k < leaves.length; k++){
                                    var cur = leaves[k];
                                    var best = cur;
                                    for(var depth = 0; depth < 4 && cur && cur.parentElement; depth++){
                                        var parent = cur.parentElement;
                                        var pt = elementLabel(parent);
                                        if(isSinglePronounCandidate(pt)){
                                            best = parent;
                                            cur = parent;
                                        } else {
                                            break;
                                        }
                                    }
                                    return best;
                                }
                                return null;
                            }

                            var sheRow = findPronounRow(/^(she|cô ấy|chị ấy)(\s|$)/i, /wish her a happy birthday|chúc cô ấy/i);
                            var heRow = findPronounRow(/^(he|anh ấy)(\s|$)/i, /wish him a happy birthday|chúc anh ấy/i);
                            var theyRow = findPronounRow(/^(they|họ)(\s|$)/i, /wish them a happy birthday|chúc họ/i);

                            var orderedPronouns = ($qGender === 'Female')
                                ? [{label:'She', el:sheRow}, {label:'They', el:theyRow}, {label:'He', el:heRow}]
                                : ($qGender === 'Male')
                                    ? [{label:'He', el:heRow}, {label:'They', el:theyRow}, {label:'She', el:sheRow}]
                                    : [{label:'They', el:theyRow}, {label:'She', el:sheRow}, {label:'He', el:heRow}];

                            var chosenPronoun = orderedPronouns.find(function(p){ return !!p.el; });
                            if(chosenPronoun && chosenPronoun.el){
                                smartClick(chosenPronoun.el);
                                try {
                                    var inner = chosenPronoun.el.querySelector && chosenPronoun.el.querySelector('span, div, p');
                                    if(inner && inner !== chosenPronoun.el) inner.click();
                                } catch(_e){}
                                return JSON.stringify({
                                    action:'PRONOUN_SELECTED',
                                    stage:'PERSONA',
                                    detail:'AI đã tự chọn dòng "' + chosenPronoun.label + '" trong form Select your pronoun...'
                                });
                            }
                        }

                        // 7. Gender selection (supports hidden input[type=radio], role=radio rows, select, and Bloks cards)
                        function matchesTargetGenderText(rawTxt, wantedGender){
                            var t = String(rawTxt || '').replace(/\s+/g, ' ').trim();
                            if(!t) return false;
                            var isFemaleOpt = /\b(female|woman|girl|she)\b|\bnữ\b/i.test(t);
                            var isMaleOpt = /\b(male|man|boy|he)\b|\bnam\b/i.test(t) && !/\bfemale\b|\bnữ\b/i.test(t);
                            return (wantedGender === 'Female') ? isFemaleOpt : isMaleOpt;
                        }
                        function resolveRadioTapContainer(r){
                            if(!r) return null;
                            var lbl = (r.closest && r.closest('label, [role="radio"], [role="listitem"], li'))
                                || (r.id ? document.querySelector('label[for="' + r.id + '"]') : null);
                            if(lbl && isVisible(lbl)) return lbl;
                            var p = r.parentElement;
                            if(p && isVisible(p)){
                                var childRadios = p.querySelectorAll ? p.querySelectorAll('input[type="radio"]') : [];
                                if(childRadios.length <= 1) return p;
                            }
                            return isVisible(r) ? r : null;
                        }
                        function readRadioOptionText(r){
                            var lbl = (r.closest && r.closest('label, [role="radio"], [role="listitem"], li'))
                                || (r.id ? document.querySelector('label[for="' + r.id + '"]') : null);
                            if(lbl){
                                var lt = elementLabel(lbl);
                                if(lt) return lt;
                            }
                            if(r.parentElement){
                                var sibRadios = r.parentElement.querySelectorAll ? r.parentElement.querySelectorAll('input[type="radio"]') : [];
                                if(sibRadios.length <= 1){
                                    var pt = elementLabel(r.parentElement);
                                    if(pt) return pt;
                                }
                            }
                            return ((r.getAttribute && r.getAttribute('aria-label')) || r.value || '');
                        }
                        var genderRadios = Array.from(document.querySelectorAll('input[type="radio"]')).filter(function(i){
                            if(i.disabled) return false;
                            var hiddenAnc = i.closest && i.closest('[aria-hidden="true"], [hidden], [inert]');
                            if(hiddenAnc) return false;
                            if(!resolveRadioTapContainer(i)) return false;
                            if(i.name === 'sex' || /gender|sex|giới tính/i.test(inputHint(i))) return true;
                            return /\b(female|male|custom)\b|\b(nữ|nam|tùy chỉnh)\b/i.test(readRadioOptionText(i));
                        });
                        var ariaRadios = Array.from(document.querySelectorAll('[role="radio"]')).filter(isVisible);
                        var genderSelect = visibleSelects.find(function(s){
                            if(s.name === 'sex' || /gender|sex|giới tính/i.test(inputHint(s))) return true;
                            var optsTxt = Array.from(s.options || []).map(function(o){ return (o.text || ''); }).join(' ');
                            return /\bfemale\b|\bnữ\b/i.test(optsTxt) && /\bmale\b|\bnam\b/i.test(optsTxt);
                        });
                        if(genderSelect){
                            var targetSexVal = ($qGender === 'Female') ? '1' : '2';
                            var matchedSexOpt = Array.from(genderSelect.options || []).find(function(o){
                                return matchesTargetGenderText(o.text, $qGender) || String(o.value) === targetSexVal;
                            });
                            if(matchedSexOpt && String(genderSelect.value) !== String(matchedSexOpt.value)){
                                setNative(genderSelect, matchedSexOpt.value);
                                filledLabels.push('Giới tính (' + $qGender + ')');
                            }
                        } else if(genderRadios.length >= 2){
                            var anyRadioChecked = genderRadios.some(function(r){
                                var tc = resolveRadioTapContainer(r);
                                return !!r.checked || (tc && tc.getAttribute && tc.getAttribute('data-pv-gender-clicked') === '1');
                            });
                            var targetVal = ($qGender === 'Female') ? '1' : '2';
                            var matchRadio = genderRadios.find(function(r){ return matchesTargetGenderText(readRadioOptionText(r), $qGender); })
                                || genderRadios.find(function(r){ return r.value === targetVal; })
                                || genderRadios[($qGender === 'Female') ? 0 : Math.min(1, genderRadios.length - 1)];
                            var radioTapEl = resolveRadioTapContainer(matchRadio) || matchRadio;
                            if(matchRadio && !anyRadioChecked){
                                smartClick(radioTapEl);
                                if(!matchRadio.checked && matchRadio !== radioTapEl){
                                    try { smartClick(matchRadio); } catch(_e){}
                                }
                                try { radioTapEl.setAttribute('data-pv-gender-clicked', '1'); } catch(_e){}
                                filledLabels.push('Giới tính (' + $qGender + ')');
                            }
                        } else if(ariaRadios.length >= 2){
                            var resolvedAria = ariaRadios.map(function(r){
                                var ownTxt = elementLabel(r);
                                var cont = r.closest ? r.closest('label, [role="button"], [role="listitem"], li, [tabindex]') : null;
                                if(cont && cont.querySelectorAll('[role="radio"]').length > 1) cont = null;
                                if(!cont && r.parentElement && r.parentElement.querySelectorAll('[role="radio"]').length <= 1) cont = r.parentElement;
                                var tapEl = (cont && isVisible(cont)) ? cont : r;
                                var fullTxt = ownTxt || (cont ? elementLabel(cont) : '') || '';
                                return { radio: r, tapEl: tapEl, text: fullTxt };
                            });
                            var anyAriaSelected = resolvedAria.some(function(item){
                                return item.radio.getAttribute('aria-checked') === 'true'
                                    || item.tapEl.getAttribute('aria-checked') === 'true'
                                    || item.tapEl.getAttribute('data-pv-gender-clicked') === '1';
                            });
                            var matchAriaItem = resolvedAria.find(function(item){ return matchesTargetGenderText(item.text, $qGender); })
                                || resolvedAria[($qGender === 'Female') ? 0 : Math.min(1, resolvedAria.length - 1)];
                            if(matchAriaItem && !anyAriaSelected){
                                smartClick(matchAriaItem.tapEl);
                                try { matchAriaItem.tapEl.setAttribute('data-pv-gender-clicked', '1'); } catch(_e){}
                                filledLabels.push('Giới tính (' + $qGender + ')');
                            }
                        } else {
                            var genderCards = Array.from(document.querySelectorAll(
                                'a, button, label, [role="button"], [role="option"], [role="listitem"], li, div[tabindex="0"], span[tabindex="0"]'
                            )).filter(function(el){
                                if(!isVisible(el) || isDisabledEl(el) || isBlockedAccountRecoveryTarget(el) || isBackOrDismissControl(el)) return false;
                                var t = elementLabel(el);
                                return t.length > 0 && t.length <= 60;
                            });
                            var hasFCard = genderCards.some(function(el){ return /^(female|nữ)(\b|\s|$)/i.test(elementLabel(el)); });
                            var hasMCard = genderCards.some(function(el){ return /^(male|nam)(\b|\s|$)/i.test(elementLabel(el)); });
                            if(/what.?s your gender|choose.*gender|select.*gender|giới tính/i.test(pageText) || (hasFCard && hasMCard)){
                                var anyCardClicked = genderCards.some(function(el){
                                    return el.getAttribute && (
                                        el.getAttribute('aria-checked') === 'true' ||
                                        el.getAttribute('aria-selected') === 'true' ||
                                        el.getAttribute('aria-pressed') === 'true' ||
                                        el.getAttribute('data-pv-gender-clicked') === '1'
                                    );
                                });
                                var wantedCardRx = ($qGender === 'Female') ? /^(female|nữ)(\b|\s|$)/i : /^(male|nam)(\b|\s|$)/i;
                                var matchedCards = genderCards.filter(function(el){ return wantedCardRx.test(elementLabel(el)); });
                                matchedCards.sort(function(a, b){ return elementLabel(a).length - elementLabel(b).length; });
                                var gOpt = matchedCards[0] || null;
                                if(gOpt && !anyCardClicked){
                                    smartClick(gOpt);
                                    try { gOpt.setAttribute('data-pv-gender-clicked', '1'); } catch(_e){}
                                    filledLabels.push('Giới tính (' + $qGender + ')');
                                }
                            }
                        }

                        // 8. Email field (never fill into mobile-only input)
                        function isMobileOnlyInput(i){
                            if(!i) return false;
                            var t = (i.type || '').toLowerCase();
                            var im = (i.getAttribute && i.getAttribute('inputmode') || '').toLowerCase();
                            var lbl = ((i.getAttribute && i.getAttribute('aria-label') || '') + ' ' + (i.placeholder || '') + ' ' + ((i.closest && i.closest('label') ? i.closest('label').innerText : '') || '')).toLowerCase();
                            if(t === 'email' || /email/.test(lbl)) return false;
                            return t === 'tel' || im === 'tel' || /mobile|phone|số điện thoại|di động/.test(lbl);
                        }
                        var emailInp = visibleInputs.find(function(i){
                            if(isMobileOnlyInput(i) || hasLoginUi) return false;
                            return i.type === 'email' || (!isAskingMobileScreen && /reg_email|email|contactpoint/.test(inputHint(i)));
                        });
                        if(!emailInp && !isAskingMobileScreen && /what.?s your email|email address|địa chỉ email/.test(pageText)){
                            emailInp = visibleInputs.find(function(i){ return i.tagName === 'INPUT' && i.type !== 'password' && !isMobileOnlyInput(i); });
                        }
                        if(emailInp && !emailInp.value){
                            setNative(emailInp, $qEmail);
                            filledLabels.push('Email');
                        }

                        // 9. Password field
                        var passInp = visibleInputs.find(function(i){
                            return (i.type === 'password' || /reg_passwd|password|mật khẩu/.test(inputHint(i))) && !hasLoginUi;
                        });
                        if(passInp && !passInp.value){
                            setNative(passInp, $qPass);
                            filledLabels.push('Mật khẩu');
                        }
                    }

                    if(filledLabels.length > 0){
                        var moved = clickNextButton();
                        return JSON.stringify({
                            action: moved ? 'FILLED_AND_NEXT' : 'FILLED',
                            stage: 'PERSONA',
                            detail: 'AI đã điền ' + filledLabels.join(', ') + (moved ? ' & bấm Next...' : '...')
                        });
                    }

                    var hasUnfilledTextOrPassword = visibleInputs.some(function(i){
                        if(i.type === 'hidden' || i.type === 'radio' || i.type === 'checkbox' || i.type === 'submit' || i.type === 'button' || i.type === 'search' || i.readOnly || i.disabled) return false;
                        return i.tagName !== 'SELECT' && !String(i.value || '').trim();
                    });
                    var hasGenderUiOnScreen = /what.?s your gender|choose.*gender|select.*gender|giới tính/i.test(pageText);
                    if(ALLOW_TAP && ALLOW_SUBMIT && (visibleInputs.length > 0 || hasGenderUiOnScreen) && !isAskingMobileScreen && !hasUnfilledTextOrPassword){
                        if(clickNextButton()){
                            return JSON.stringify({
                                action: 'FILLED_AND_NEXT',
                                stage: 'PERSONA',
                                detail: 'AI đã kiểm tra xong biểu mẫu — đang bấm Next...'
                            });
                        }
                    }

                    // 9.5 Terms & Conditions / Mandatory Switches / "Agree to all" MUST run before "I agree"
                    function isToggleControlVisible(el){
                        if(isVisible(el)) return true;
                        var holder = el.closest ? el.closest('label, [role="listitem"], [role="switch"], div') : el.parentElement;
                        return holder ? isVisible(holder) : false;
                    }
                    var uncheckedTermsControls = Array.from(
                        document.querySelectorAll('input[type="checkbox"], [role="switch"], [role="checkbox"], [aria-checked="false"]')
                    ).filter(function(el){
                        if(!isToggleControlVisible(el)) return false;
                        if(el.tagName === 'INPUT') return !el.checked;
                        var checkedAttr = el.getAttribute('aria-checked');
                        return checkedAttr !== 'true';
                    });
                    var isTermsScreen = /terms and conditions|terms of service|agree to all|mandatory|điều khoản dịch vụ|đồng ý tất cả/.test(pageText);
                    var agreeToAllBtn = findClickable(/^(Agree to all|Select all|Accept all|Đồng ý tất cả|Chọn tất cả)$/i);
                    var rawAgreeSubmit = findClickableRaw(/^(I agree|Agree|Tôi đồng ý|Đồng ý)$/i, true);
                    var agreeSubmitDisabled = rawAgreeSubmit ? isDisabledEl(rawAgreeSubmit) : false;
                    var agreeAllGuardFresh = !window.__pvAgreeAllAt || (Date.now() - window.__pvAgreeAllAt > 2500);

                    if(ALLOW_TAP && (uncheckedTermsControls.length > 0 || (isTermsScreen && agreeToAllBtn && (agreeSubmitDisabled || window.__pvAgreeAllUrl !== window.location.href)))){
                        if(agreeToAllBtn && agreeAllGuardFresh){
                            window.__pvAgreeAllAt = Date.now();
                            window.__pvAgreeAllUrl = window.location.href;
                            smartClick(agreeToAllBtn);
                            return JSON.stringify({
                                action:'TERMS_AGREE_ALL',
                                stage:'TAP_DRAG',
                                detail:'AI đang bấm "Agree to all" để bật điều khoản...'
                            });
                        }
                        if(uncheckedTermsControls.length > 0){
                            uncheckedTermsControls.forEach(function(sw){
                                var target = sw;
                                if(sw.tagName === 'INPUT' && !isVisible(sw) && sw.closest('label')){
                                    target = sw.closest('label');
                                }
                                smartClick(target);
                            });
                            return JSON.stringify({
                                action:'TERMS_TOGGLED',
                                stage:'TAP_DRAG',
                                detail:'AI đang bật ' + uncheckedTermsControls.length + ' công tắc điều khoản bắt buộc...'
                            });
                        }
                    }

                    // 10. Save login info / Terms / Onboarding Skip / Next / Sign Up
                    if(ALLOW_TAP && ALLOW_SUBMIT){
                        var interstitialBtn = findClickable(/^(I agree|Agree|Sign Up|Save|Save info|Save your login info|Not now|Skip|Use Data|No thanks|Allow|OK|Confirm|Send code|Continue|Next|Đăng ký|Tôi đồng ý|Đồng ý|Lưu|Lúc khác|Bỏ qua|Không, cảm ơn|Xác nhận|Gửi mã|Tiếp|Tiếp theo|Tiếp tục)$/i);
                        if(interstitialBtn){
                            smartClick(interstitialBtn);
                            return JSON.stringify({
                                action:'NEXT_STEP',
                                stage:'TAP_DRAG',
                                detail:'AI đang bấm "' + elementLabel(interstitialBtn) + '"...'
                            });
                        }
                    }

                    scrollDownPage();
                    return JSON.stringify({action:'IDLE_SCAN', stage:'TAP_DRAG', detail:'AI đang quét biểu mẫu trang web...'});
                } catch(err) {
                    return JSON.stringify({action:'ERROR', stage:'TAP_DRAG', detail:'AI DOM scan: ' + err.message});
                }
            })();
        """.trimIndent()
    }

    data class HumanFormStepPlan(
        val action: String,
        val stage: String,
        val detail: String,
        val targetId: String = "",
        val fieldLabel: String = "",
        val valueToType: String = "",
        val tapXNorm: Float = -1f,
        val tapYNorm: Float = -1f,
        val needsScrollWait: Boolean = false
    )

    fun parseHumanFormStepPlan(rawJsResult: String): HumanFormStepPlan? {
        val trimmed = rawJsResult.trim()
        if (trimmed.isEmpty() || trimmed == "null") return null
        val obj = try {
            if (trimmed.startsWith("{")) {
                JSONObject(trimmed)
            } else {
                val decoded = JSONObject("{\"v\":$trimmed}").optString("v")
                if (decoded.isNotBlank()) JSONObject(decoded) else null
            }
        } catch (_: Exception) {
            null
        } ?: return null

        return HumanFormStepPlan(
            action = obj.optString("action"),
            stage = obj.optString("stage"),
            detail = obj.optString("detail"),
            targetId = obj.optString("targetId"),
            fieldLabel = obj.optString("fieldLabel"),
            valueToType = obj.optString("valueToType"),
            tapXNorm = obj.optDouble("tapXNorm", -1.0).toFloat(),
            tapYNorm = obj.optDouble("tapYNorm", -1.0).toFloat(),
            needsScrollWait = obj.optBoolean("needsScrollWait", false)
        )
    }

    fun buildInspectNextHumanStepJs(
        persona: IsolatedAiPersona,
        agentConfig: CustomAiAgentConfig = CustomAiAgentConfig()
    ): String {
        val qFirst = JSONObject.quote(persona.firstName)
        val qLast = JSONObject.quote(persona.lastName)
        val qFull = JSONObject.quote(persona.fullName)
        val qEmail = JSONObject.quote(persona.email)
        val qPass = JSONObject.quote(persona.password)
        val qGender = JSONObject.quote(persona.gender)
        val m = persona.dobMonth
        val d = persona.dobDay
        val y = persona.dobYear
        val age = (currentCalendarYear() - persona.dobYear).coerceIn(18, 80)

        val allowPersona = if (agentConfig.canAutoFillPersona) "true" else "false"
        val allowOtp = if (agentConfig.canAutoFillOtp) "true" else "false"
        val allowCaptcha = if (agentConfig.canSolveCaptcha) "true" else "false"
        val allow282 = if (agentConfig.canHandleCheckpoint282) "true" else "false"
        val allowTap = if (agentConfig.canAutoTapAndDrag) "true" else "false"
        val allowSubmit = if (agentConfig.autoSubmitForms) "true" else "false"

        return """
            (function(){
                try {
                    document.cookie = 'locale=en_US; path=/; domain=.facebook.com; max-age=31536000';
                    $JS_HELPERS

                    var ALLOW_PERSONA = $allowPersona;
                    var ALLOW_OTP = $allowOtp;
                    var ALLOW_CAPTCHA = $allowCaptcha;
                    var ALLOW_282 = $allow282;
                    var ALLOW_TAP = $allowTap;
                    var ALLOW_SUBMIT = $allowSubmit;

                    function elementLabel(el){
                        return ((el.innerText || el.textContent || el.value || el.getAttribute('aria-label') || '') + '').replace(/\s+/g, ' ').trim();
                    }
                    function markTarget(el){
                        if(!el) return '';
                        window.__pvTargetSeq = (window.__pvTargetSeq || 0) + 1;
                        var id = 'pv_h_' + window.__pvTargetSeq;
                        try { el.setAttribute('data-pv-human-target', id); } catch(_e){}
                        return id;
                    }
                    function buildTapPlan(action, stage, detail, el, fieldLabel){
                        var coords = elementViewportCoords(el);
                        var tid = markTarget(el);
                        return JSON.stringify({
                            action: action,
                            stage: stage,
                            detail: detail,
                            targetId: tid,
                            fieldLabel: fieldLabel || '',
                            valueToType: '',
                            tapXNorm: coords.xNorm,
                            tapYNorm: coords.yNorm,
                            needsScrollWait: coords.needsScroll
                        });
                    }
                    function buildTypePlan(action, stage, detail, el, fieldLabel, valueToType){
                        var coords = elementViewportCoords(el);
                        var tid = markTarget(el);
                        return JSON.stringify({
                            action: action,
                            stage: stage,
                            detail: detail,
                            targetId: tid,
                            fieldLabel: fieldLabel,
                            valueToType: String(valueToType || ''),
                            tapXNorm: coords.xNorm,
                            tapYNorm: coords.yNorm,
                            needsScrollWait: coords.needsScroll
                        });
                    }
                    var BLOCKED_RECOVERY_REGEX = /\b(find my account|find your account|find account|already have an account|i already have an account|log into another account|forgot(?:ten)? password|forgot account|tìm tài khoản|đã có tài khoản|quên mật khẩu)\b/i;
                    function isBlockedAccountRecoveryTarget(el){
                        if(!el) return false;
                        var txt = elementLabel(el);
                        var aria = (el.getAttribute && el.getAttribute('aria-label') || '');
                        var href = (el.getAttribute && el.getAttribute('href') || '');
                        return BLOCKED_RECOVERY_REGEX.test(txt) || BLOCKED_RECOVERY_REGEX.test(aria) || /\/login\/identify|\/recover\//i.test(href);
                    }
                    function findClickableRaw(regex, allowDisabled){
                        var nodes = Array.from(document.querySelectorAll('a, button, [role="button"], input[type="submit"], input[type="button"], [role="link"], div[tabindex="0"], span[tabindex="0"], div[aria-label], span[aria-label]'));
                        var matched = nodes.filter(function(el){
                            if(!isVisible(el)) return false;
                            if(!allowDisabled && isDisabledEl(el)) return false;
                            if(isBlockedAccountRecoveryTarget(el) || isBackOrDismissControl(el)) return false;
                            var txt = elementLabel(el);
                            return txt.length > 0 && txt.length <= 80 && regex.test(txt);
                        });
                        if(matched.length > 0){
                            matched.sort(function(a, b){ return elementLabel(a).length - elementLabel(b).length; });
                            return matched[0];
                        }
                        var leaves = Array.from(document.querySelectorAll('span, div, p, a')).filter(function(el){
                            if(!isVisible(el)) return false;
                            if(el.children && el.children.length > 2) return false;
                            var txt = elementLabel(el);
                            return txt.length > 0 && txt.length <= 48 && regex.test(txt);
                        });
                        for(var i = 0; i < leaves.length; i++){
                            var parentBtn = leaves[i].closest('a, button, [role="button"], [role="link"], [tabindex]');
                            var candidate = (parentBtn && isVisible(parentBtn)) ? parentBtn : leaves[i];
                            if(isBlockedAccountRecoveryTarget(candidate) || isBackOrDismissControl(candidate)) continue;
                            if(!allowDisabled && isDisabledEl(candidate)) continue;
                            return candidate;
                        }
                        return null;
                    }
                    function findClickable(regex){ return findClickableRaw(regex, false); }
                    function findNextButton(){
                        if(!ALLOW_TAP || !ALLOW_SUBMIT) return null;
                        var btn = findClickable(/^(Next|Continue|Sign Up|I agree|Agree|Confirm|Send code|Submit|Create account|Tiếp|Tiếp theo|Tiếp tục|Đăng ký|Tôi đồng ý|Đồng ý|Xác nhận|Gửi mã)$/i)
                            || Array.from(document.querySelectorAll('button[name="websubmit"], button[type="submit"], input[type="submit"]')).find(function(el){ return isVisible(el) && !isDisabledEl(el) && !isBlockedAccountRecoveryTarget(el) && !isBackOrDismissControl(el); });
                        return (btn && isVisible(btn) && !isDisabledEl(btn) && !isBlockedAccountRecoveryTarget(btn) && !isBackOrDismissControl(btn)) ? btn : null;
                    }
                    function inputHint(i){
                        var parentLbl = (i.closest && i.closest('label') ? i.closest('label').innerText : '') || '';
                        var labelledById = i.getAttribute ? (i.getAttribute('aria-labelledby') || '') : '';
                        var labelledByEl = labelledById ? document.getElementById(labelledById) : null;
                        var labelledByTxt = labelledByEl ? (labelledByEl.innerText || labelledByEl.textContent || '') : '';
                        return ((i.name||'') + ' ' + (i.id||'') + ' ' + (i.getAttribute('aria-label')||'') + ' ' + (i.placeholder||'') + ' ' + (i.autocomplete||'') + ' ' + parentLbl + ' ' + labelledByTxt).toLowerCase();
                    }
                    function scrollDownSmooth(){
                        try { window.scrollBy({top: 380, behavior: 'smooth'}); } catch(_e){ try { window.scrollBy(0, 380); } catch(_e2){} }
                    }

                    var pageText = ((document.body && document.body.innerText) ? document.body.innerText : '').toLowerCase();
                    var pathname = (window.location && window.location.pathname ? window.location.pathname : '').toLowerCase();
                    var visibleInputs = Array.from(document.querySelectorAll('input, select, textarea')).filter(isVisible);
                    var visibleSelects = visibleInputs.filter(function(i){ return i.tagName === 'SELECT'; });

                    // Precompute active registration-step and login-screen signals
                    var hasLoginInput = visibleInputs.some(function(i){ return i.name === 'email' || i.name === 'pass'; });
                    var hasVisiblePasswordInput = visibleInputs.some(function(i){ return i.type === 'password'; });
                    var hasFormStepText = /what.?s your name|enter your name|full name|what.?s your birthday|when.?s your birthday|date of birth|what.?s your gender|select your pronoun|what.?s your mobile|enter.*mobile|what.?s your email|enter your email|enter an email|create a password|choose a password|new password|agree to facebook|terms and conditions|terms of service|privacy policy|agree to all|save your login|confirmation code|enter the code|enter the \d+-digit|mã xác nhận|tên bạn là gì|sinh nhật|ngày sinh|giới tính|điều khoản/.test(pageText);
                    var hasRegUiControls = visibleInputs.some(function(i){
                        return i.type !== 'hidden' && (!hasLoginInput || hasFormStepText);
                    }) || Array.from(document.querySelectorAll('[role="radio"], [role="switch"], [role="checkbox"], [role="combobox"]')).some(isVisible);
                    var isSplashOnlyUi = !hasLoginInput && !hasRegUiControls && !hasFormStepText
                        && /join facebook|create a facebook account|create an account to connect|get started|tham gia facebook|tạo tài khoản facebook/i.test(pageText);
                    var isActiveRegStep = (!isSplashOnlyUi && /\/reg|\/r\.php|create_account|signup|\/nt\/screen|\/consent|\/confirm|confirmemail|save-device|\/checkpoint/.test(pathname))
                        || hasFormStepText;
                    var hasExplicitRegSignal = isActiveRegStep || visibleInputs.some(function(i){
                        return /first|last|surname|given-name|family-name|fullname|full name|birthday|birth|dob|month|day|year|reg_email|contactpoint|reg_passwd|new-password|conf_code|approvals_code|one-time-code|tên|họ|sinh|mật khẩu/i.test(inputHint(i));
                    });
                    var createLink = Array.from(document.querySelectorAll('a[href*="/reg"], a[href*="create_account"], [data-testid*="open-registration"], [data-sigil*="signup"], [aria-label*="Create new account" i], [aria-label*="Tạo tài khoản mới" i]')).find(function(el){ return isSplashButtonActiveAndVisible(el); })
                        || (function(){
                            var cb = findClickable(/^(?:Create new account|Create New Account|Create new Facebook account|Create account|Tạo tài khoản mới)$/i)
                                || findClickable(/Create new account|Create new Facebook account|Tạo tài khoản mới/i);
                            return (cb && isSplashButtonActiveAndVisible(cb)) ? cb : null;
                        })();
                    var hasLoginUi = !hasExplicitRegSignal && !hasRegUiControls && (
                        (/(?:log\s*in|đăng nhập)/.test(pageText) && /(?:forgot(?:ten)?\s*password|forgot\s*account|find\s*your\s*account|quên mật khẩu|tìm tài khoản)/.test(pageText))
                        || (hasLoginInput && !/already have an account/.test(pageText))
                    );

                    // 0. Cookie consent
                    var cookieBtn = findClickable(/^(Allow all cookies|Accept all|Allow essential and optional cookies)$/i);
                    if(cookieBtn && ALLOW_TAP){
                        return buildTapPlan('HUMAN_TAP_AND_ADVANCE', 'TAP_DRAG', 'AI đang chạm chấp nhận cookie...', cookieBtn, 'COOKIE_ACCEPTED');
                    }

                    // 0b. Account creation splash
                    if(visibleInputs.length === 0 && /creating your account|setting up your account|just a moment|almost done|đang tạo tài khoản|vui lòng đợi/.test(pageText)){
                        return JSON.stringify({action:'CREATING_ACCOUNT', stage:'PERSONA', detail:'Facebook đang khởi tạo tài khoản sau bước I agree — chờ chuyển sang màn hình OTP...'});
                    }

                    // 0c. "Incorrect password" popup/error right after pressing "I agree" -> tap "Try again" & refresh app for OTP
                    var pwdErrRegex = /incorrect password|password.*is incorrect|password you entered is incorrect|wrong password|mật khẩu không đúng|sai mật khẩu|mật khẩu không chính xác/i;
                    var incorrectPwdDialog = Array.from(document.querySelectorAll('[role="dialog"], [aria-modal="true"]')).find(function(dlg){
                        return isVisible(dlg) && pwdErrRegex.test((dlg.innerText || dlg.textContent || '').toLowerCase());
                    });
                    var hasIncorrectPwdError = !!incorrectPwdDialog || (!hasVisiblePasswordInput && pwdErrRegex.test(pageText));
                    if(hasIncorrectPwdError && (!hasLoginUi || !createLink || !!incorrectPwdDialog || /\/reg|\/consent|\/nt\/screen|\/confirm/.test(pathname))){
                        var tryAgainBtn = findClickable(/^(?:Try again|Try Again|Thử lại)$/i)
                            || findClickable(/Try again|Thử lại/i)
                            || (!createLink ? findClickable(/^(?:OK|Close|Dismiss|Đóng)$/i) : null);
                        if(tryAgainBtn && ALLOW_TAP){
                            return buildTapPlan(
                                'HUMAN_TAP_AND_ADVANCE',
                                'OTP',
                                'Phát hiện lỗi Incorrect password sau I agree — AI đang bấm "' + elementLabel(tryAgainBtn) + '" & làm mới app để điền OTP...',
                                tryAgainBtn,
                                'INCORRECT_PWD_TRY_AGAIN'
                            );
                        }
                        if(!createLink){
                            return JSON.stringify({
                                action:'REFRESH_FOR_OTP',
                                stage:'OTP',
                                detail:'Phát hiện lỗi Incorrect password — AI đang làm mới app để chuyển sang điền OTP...'
                            });
                        }
                    }

                    // 0d. If stuck on standalone "Find your account" (/login/identify or /recover/), bounce cleanly back to registration
                    var isIdentifyOrRecoverPath = /\/login\/identify|\/recover\//i.test(pathname);
                    var isStandaloneFindAccountScreen = !isActiveRegStep && !hasRegUiControls && !hasExplicitRegSignal && !createLink
                        && (/find your account|find my account|enter your email or mobile number to search|tìm tài khoản của bạn/.test(pageText) && !/get started|bắt đầu/.test(pageText));
                    if(isIdentifyOrRecoverPath || isStandaloneFindAccountScreen){
                        return JSON.stringify({
                            action:'BACK_FROM_FIND_ACCOUNT',
                            stage:'TAP_DRAG',
                            detail:'Đang thoát trang Find account để quay lại màn hình đăng ký...'
                        });
                    }

                    // 1a. CAPTCHA detection (6-digit / text CAPTCHA strictly uses ML Kit + AutoFill, NEVER AI Agent)
                    var hasExplicitSliderText = /slide to verify|drag the slider|drag the puzzle|kéo để xác minh|ghép hình|slide right/i.test(pageText)
                        || !!document.querySelector('[class*="slider" i][class*="captcha" i], [class*="puzzle" i], [id*="captcha" i] [role="slider"]');
                    var hasCaptchaImageEl = !!document.querySelector('img[src*="captcha" i], img[alt*="captcha" i], canvas[class*="captcha" i], [id*="captcha" i] img, [class*="captcha" i] img, [id*="captcha" i] canvas, [class*="captcha" i] canvas');
                    var hasCaptchaInputEl = !!document.querySelector('input[name*="captcha" i], input[id*="captcha" i], input[name*="security" i], input[name*="answer" i]');
                    var hasCaptchaHint = /confirm you.?re human|enter the text from the image|enter the characters|enter the numbers?|type the numbers?|enter the digits?|type the text|what number|security check|security code|captcha|not a robot|xác nhận bạn là người thật|nhập các ký tự|nhập các số|nhập dãy số|nhập 6 số|nhập số|mã bảo mật/.test(pageText)
                        || hasCaptchaImageEl || hasCaptchaInputEl || !!document.querySelector('iframe[src*="captcha" i], iframe[src*="recaptcha" i]');
                    var isExplicitEmailOrSmsOtp = /we sent a.*code|we sent an email|check your email|sent to .*@|confirmation code.*email|approvals_code|one-time-code|đã gửi mã|kiểm tra email/.test(pageText)
                        || !!document.querySelector('input[name="approvals_code"], input[name="conf_code"], input[autocomplete="one-time-code"]');
                    var captchaInp = (hasCaptchaHint && !isExplicitEmailOrSmsOtp && !hasExplicitSliderText) ? visibleInputs.find(function(i){
                        if(i.type === 'hidden' || i.type === 'password' || i.type === 'email' || i.type === 'search' || i.type === 'checkbox' || i.type === 'radio' || i.type === 'submit' || i.type === 'button' || i.type === 'file') return false;
                        return /captcha|security|code|text|number|digit|numeric|answer|type the text|ký tự|số|mã/i.test(inputHint(i) + ' ' + (i.getAttribute('inputmode')||''))
                            || i.type === 'text' || i.type === 'number' || i.type === 'tel' || !i.type;
                    }) : null;
                    if(captchaInp && !captchaInp.value){
                        return buildTypePlan(
                            'MLKIT_AUTOFILL_CAPTCHA',
                            'PERSONA',
                            'Phát hiện CAPTCHA — bấm Hear this code nghe mã & AutoFill điền...',
                            captchaInp,
                            'CAPTCHA',
                            ''
                        );
                    }

                    var hasSliderOrPuzzleCaptcha = hasExplicitSliderText
                        || (!captchaInp && !!document.querySelector('iframe[src*="captcha" i], iframe[src*="recaptcha" i], iframe[src*="arkoselabs" i], iframe[src*="hcaptcha" i], iframe[src*="turnstile" i]'));
                    if(hasSliderOrPuzzleCaptcha){
                        if(!ALLOW_CAPTCHA) return JSON.stringify({action:'PERMISSION_BLOCKED', stage:'CAPTCHA', detail:'Quyền Giải CAPTCHA đang TẮT tại AI Panel.'});
                        return JSON.stringify({action:'NEED_VISION_CAPTCHA', stage:'CAPTCHA', detail:'Captcha Agent phát hiện thanh trượt / lưới ảnh — đang bàn giao Vision & Gesture Agent...'});
                    }

                    // 1b. OTP screen
                    var otpInp = visibleInputs.find(function(i){
                        return /code|otp|approvals_code|conf_code|one-time-code|mã/.test(inputHint(i)) || i.name === 'n' || i.name === 'pin';
                    });
                    var singleOtpBoxes = visibleInputs.filter(function(i){
                        return i.tagName === 'INPUT' && (i.maxLength === 1 || i.getAttribute('maxlength') === '1') &&
                            (i.type === 'text' || i.type === 'tel' || i.type === 'number' || !i.type);
                    });
                    var isOtpScreenText = /confirmation code|verification code|enter code|enter the code|enter the \d+[- ]digit code|confirm your account|we sent a.*code|we sent an email|check your email|mã xác nhận|mã xác thực|nhập mã gồm|nhập mã của bạn|đã gửi mã/.test(pageText);
                    if(!otpInp && isOtpScreenText){
                        otpInp = visibleInputs.find(function(i){
                            return i.tagName === 'INPUT' &&
                                (i.type === 'number' || i.type === 'tel' || i.type === 'text' || !i.type) &&
                                !/email|pass|first|last|name|mobile|phone|search/.test(inputHint(i));
                        });
                    }
                    if((otpInp || (isOtpScreenText && visibleInputs.length > 0)) && (!hasCaptchaHint || isExplicitEmailOrSmsOtp)){
                        if(!ALLOW_OTP) return JSON.stringify({action:'PERMISSION_BLOCKED', stage:'OTP', detail:'Quyền Tự điền OTP đang TẮT tại AI Panel — vui lòng nhập OTP thủ công.'});
                        var existingOtp = '';
                        if(singleOtpBoxes.length >= 4){
                            existingOtp = singleOtpBoxes.map(function(b){ return String(b.value || '').trim(); }).join('');
                        } else {
                            existingOtp = (otpInp && otpInp.value ? String(otpInp.value).trim() : '');
                        }
                        if(/^\d{5,8}$/.test(existingOtp)){
                            var otpBtn = findNextButton();
                            if(otpBtn){
                                return buildTapPlan('HUMAN_TAP_AND_ADVANCE', 'OTP', 'AI đang bấm xác nhận OTP (' + existingOtp + ')...', otpBtn, 'NEXT_STEP');
                            }
                            return JSON.stringify({action:'FILLED', stage:'OTP', detail:'AI đã điền OTP (' + existingOtp + ')...'});
                        }
                        return JSON.stringify({action:'WAIT_OTP', stage:'OTP', detail:'AI đã tới bước nhập mã OTP cho ' + $qEmail});
                    }
                    if(isOtpScreenText && visibleInputs.length === 0 && ALLOW_TAP && ALLOW_SUBMIT){
                        var sendCodeBtn = findClickable(/^(Continue|Send code|Next|Tiếp tục|Gửi mã|Tiếp)$/i);
                        if(sendCodeBtn){
                            return buildTapPlan('HUMAN_TAP_AND_ADVANCE', 'OTP', 'AI đang bấm "' + elementLabel(sendCodeBtn) + '" để nhận mã OTP...', sendCodeBtn, 'NEXT_STEP');
                        }
                    }

                    // 1c. Checkpoint 282
                    var isCheckpoint282 = /\/checkpoint|\/login\/checkpoint|\/c\/|security\/?/.test(pathname)
                        || /we suspended your account|180 days|disagree with decision|confirm you.?re human|confirm you're human|enter the characters|security check|upload a selfie|upload a photo of yourself|take a selfie|tài khoản của bạn đã bị tạm khóa|180 ngày|xác nhận bạn là người thật|nhập các ký tự|bạn có.*ngày|xác minh danh tính/.test(pageText);
                    if(isCheckpoint282){
                        if(!ALLOW_282) return JSON.stringify({action:'PERMISSION_BLOCKED', stage:'CHECKPOINT_282', detail:'Quyền Xử lý Checkpoint 282 đang TẮT tại AI Panel.'});
                        var allFileInps = Array.from(document.querySelectorAll('input[type="file"]'));
                        var emptyFileInp = allFileInps.find(function(f){ return !f.files || f.files.length === 0; });
                        var hasUploadBtn = findClickable(/Upload\s*(a\s*|an\s*)?(photo|image|selfie|id)|Choose\s*(a\s*)?(file|photo)|Take\s*(a\s*)?selfie|Add photo|Tải ảnh|Chọn ảnh|Chọn tệp/i);
                        var isSelfieText = /upload a selfie|upload a photo|upload an image|upload image|photo of yourself|take a selfie|clear photo of your face|ảnh chụp chân dung|tải ảnh của bạn|tải ảnh lên/i.test(pageText);
                        var is282SubmittedReview = /we received your information|you submitted an appeal|we.?re reviewing your info|check back here for the result|usually takes us just over a day|đã nhận được thông tin|bạn đã gửi kháng nghị|chúng tôi đang xem xét thông tin/i.test(pageText) && !hasUploadBtn;
                        if(is282SubmittedReview){
                            return JSON.stringify({action:'CHECKPOINT_282_COMPLETED', stage:'CHECKPOINT_282', detail:'Đã hoàn tất gửi xác minh 282 — AI tự động dừng.'});
                        }
                        if((emptyFileInp && isSelfieText) || (hasUploadBtn && (isSelfieText || allFileInps.length > 0 || /upload\s*(an?\s*)?(image|photo|selfie)|tải ảnh/i.test(elementLabel(hasUploadBtn))))){
                            return JSON.stringify({action:'NEED_SELFIE_UPLOAD', stage:'CHECKPOINT_282', detail:'Phát hiện Checkpoint 282 yêu cầu Selfie — đang tải ảnh, bấm Upload image 2 lần & Submit...'});
                        }
                        if(ALLOW_TAP && ALLOW_SUBMIT){
                            var appealBtn = findClickable(/^(Continue|Next|Confirm|Submit|Send|Appeal|Disagree with decision|Request review|Get started|Get Started|Tiếp tục|Gửi|Xác nhận|Khiếu nại|Không đồng ý|Yêu cầu xem xét|Bắt đầu)$/i)
                                || Array.from(document.querySelectorAll('button[type="submit"], input[type="submit"]')).find(isVisible);
                            if(appealBtn){
                                return buildTapPlan('HUMAN_TAP_AND_ADVANCE', 'CHECKPOINT_282', 'Checkpoint 282: AI đang bấm "' + elementLabel(appealBtn) + '"...', appealBtn, 'NEXT_STEP');
                            }
                        }
                    }

                    // 1d. Post-OTP onboarding & clean logged-in session completion (avoid hammering brand-new accounts)
                    var hasLoggedInUserCookie = /(?:^|;\s*)c_user=\d{6,}/.test(document.cookie || '');
                    var hasLoggedInFeedUi = !hasLoginInput && !hasLoginUi && !createLink
                        && !!document.querySelector('[aria-label*="What\'s on your mind" i], [aria-label*="Create a post" i], [aria-label*="News Feed" i], [aria-label*="Notifications" i], [aria-label*="Friend requests" i], a[href*="/profile.php"], a[href*="/notifications"], [data-sigil*="feed"]');
                    var isRegOrVerifyUrl = /\/reg\b|\/r\.php|create_account|signup|\/confirm|confirmemail|\/consent|\/checkpoint|\/login\/checkpoint|\/recover|\/login\/identify/i.test(pathname);
                    var hasSignupFormFields = visibleInputs.some(function(i){
                        return i.type === 'password' || i.type === 'email' || /first|last|surname|birthday|birth|dob|sex|gender|reg_email|reg_passwd|conf_code|approvals_code|one-time-code|captcha/i.test(inputHint(i));
                    });
                    var isOnboardingNux = /\/save-device|\/nux|\/welcome|\/getting_started|\/onboarding/i.test(pathname)
                        || /save your login info|save login info|turn on notifications|add a profile picture|add a photo|find your friends|get started with contacts|welcome to facebook|lưu thông tin đăng nhập|bật thông báo|thêm ảnh đại diện/i.test(pageText);
                    if((hasLoggedInUserCookie || hasLoggedInFeedUi) && !isRegOrVerifyUrl && !isOtpScreenText && !isCheckpoint282 && !hasSignupFormFields && !isSplashOnlyUi){
                        if(isOnboardingNux && ALLOW_TAP && ALLOW_SUBMIT){
                            var nuxBtn = findClickable(/^(Save|Save info|Save your login info|Not now|Skip|Use Data|No thanks|Continue|Next|OK|Allow|Lưu|Lưu thông tin|Lúc khác|Bỏ qua|Không, cảm ơn|Tiếp tục|Tiếp)$/i);
                            if(nuxBtn){
                                return buildTapPlan('HUMAN_TAP_AND_ADVANCE', 'TAP_DRAG', 'AI đang hoàn tất bước chào mừng "' + elementLabel(nuxBtn) + '"...', nuxBtn, 'NEXT_STEP');
                            }
                        }
                        return JSON.stringify({
                            action:'ACCOUNT_CREATED_SUCCESS',
                            stage:'PERSONA',
                            detail:'Đăng ký thành công — đang ổn định phiên tài khoản mới...'
                        });
                    }

                    // 2. Join Facebook / Get started splash screen BEFORE login/createLink ONLY when not on an active reg form
                    var getStartedBtn = Array.from(document.querySelectorAll('[aria-label="Get started" i], [aria-label="Get Started" i], [aria-label*="Get started" i], [aria-label*="Bắt đầu" i]')).find(function(el){
                        return isSplashButtonActiveAndVisible(el) && !isBlockedAccountRecoveryTarget(el);
                    }) || (function(){
                        var gb = findClickable(/^(?:Get started|Get Started|Bắt đầu)$/i) || findClickable(/^(?:Get started|Bắt đầu)\b/i);
                        return (gb && isSplashButtonActiveAndVisible(gb)) ? gb : null;
                    })();
                    var isJoinSplashScreen = !hasExplicitRegSignal && !hasRegUiControls && !hasLoginInput
                        && /join facebook|create a facebook account|create an account to connect|get started|tham gia facebook|tạo tài khoản facebook/i.test(pageText);

                    if(getStartedBtn && isJoinSplashScreen && ALLOW_TAP){
                        return buildTapPlan('HUMAN_TAP_AND_ADVANCE', 'TAP_DRAG', 'AI đang bấm nút "Get Started" (không chọn Find my account)...', getStartedBtn, 'CLICKED_GET_STARTED');
                    }

                    // 2b. Login / Landing -> Create new account (or "Get started")
                    if(!hasExplicitRegSignal && !hasRegUiControls && (createLink || visibleInputs.length === 0 || hasLoginUi)){
                        if(createLink && ALLOW_TAP){
                            return buildTapPlan('HUMAN_TAP_AND_ADVANCE', 'TAP_DRAG', 'AI đang chạm nút "Create new account"...', createLink, 'CLICKED_CREATE');
                        }
                        if(getStartedBtn && !hasLoginInput && ALLOW_TAP){
                            return buildTapPlan('HUMAN_TAP_AND_ADVANCE', 'TAP_DRAG', 'AI đang bấm nút "Get Started" (không chọn Find my account)...', getStartedBtn, 'CLICKED_GET_STARTED');
                        }
                        if(hasLoginUi){
                            return JSON.stringify({action:'SCROLLING_FOR_CREATE', stage:'TAP_DRAG', detail:'AI đang cuộn xuống tìm nút "Create new account"...'});
                        }
                    }

                    // 3. Get started splash fallback (only when truly no active reg form/inputs exist)
                    if(getStartedBtn && !hasExplicitRegSignal && !hasRegUiControls && visibleInputs.length === 0 && !hasLoginInput && ALLOW_TAP){
                        return buildTapPlan('HUMAN_TAP_AND_ADVANCE', 'TAP_DRAG', 'AI đang bấm nút "Get Started" (không chọn Find my account)...', getStartedBtn, 'CLICKED_GET_STARTED');
                    }

                    // 4. Switch mobile -> email (default to Email registration)
                    var hasVisibleEmailInp = visibleInputs.some(function(i){ return i.type === 'email'; });
                    var isAskingMobileScreen = !hasVisibleEmailInp
                        && /what.?s your mobile|enter.*mobile number|mobile number where|phone number|nhập số di động|số điện thoại của bạn/.test(pageText)
                        && !/what.?s your email|enter your email|enter an email|địa chỉ email của bạn/.test(pageText);
                    var useEmailBtn = findClickable(/Sign up with e-?mail|Use e-?mail|Use your e-?mail|Continue with e-?mail|Register with e-?mail|E-?mail instead|Đăng ký bằng (?:địa chỉ )?e-?mail|Dùng (?:địa chỉ )?e-?mail|Sử dụng (?:địa chỉ )?e-?mail/i);
                    if(useEmailBtn && !/mobile|phone|số điện thoại/i.test(elementLabel(useEmailBtn)) && ALLOW_TAP){
                        return buildTapPlan('HUMAN_TAP_AND_ADVANCE', 'PERSONA', 'AI đang chuyển sang mặc định đăng ký bằng Email...', useEmailBtn, 'SWITCH_TO_EMAIL');
                    }

                    // 5..9: Fill ONE empty field at a time like a real human!
                    if(ALLOW_PERSONA){
                        // 5. Name fields
                        var firstInp = visibleInputs.find(function(i){ return /first|tên|given-name/.test(inputHint(i)); });
                        var lastInp = visibleInputs.find(function(i){ return /last|surname|họ|family-name/.test(inputHint(i)); });
                        var fullInp = visibleInputs.find(function(i){ return /fullname|full name|họ và tên/.test(inputHint(i)); });
                        if(!firstInp && !lastInp && !fullInp && /what.?s your name|enter your name|tên bạn là gì/.test(pageText)){
                            var textInps = visibleInputs.filter(function(i){ return i.tagName === 'INPUT' && (i.type === 'text' || !i.type); });
                            if(textInps.length >= 2){ firstInp = textInps[0]; lastInp = textInps[1]; }
                            else if(textInps.length === 1){
                                if(/full|your name|họ tên|họ và tên/.test(inputHint(textInps[0]))){ fullInp = textInps[0]; }
                                else { firstInp = textInps[0]; }
                            }
                        }
                        if(firstInp && !firstInp.value){
                            return buildTypePlan('HUMAN_TYPE_FIELD', 'PERSONA', 'AI đang gõ Tên từng ký tự...', firstInp, 'Tên', $qFirst);
                        }
                        if(lastInp && !lastInp.value){
                            return buildTypePlan('HUMAN_TYPE_FIELD', 'PERSONA', 'AI đang gõ Họ từng ký tự...', lastInp, 'Họ', $qLast);
                        }
                        if(fullInp && !fullInp.value){
                            return buildTypePlan('HUMAN_TYPE_FIELD', 'PERSONA', 'AI đang gõ Họ tên...', fullInp, 'Họ tên', $qFull);
                        }

                        // 6. Birthday fields (one control at a time)
                        var bMonth = document.querySelector('select[name="birthday_month"], #month');
                        var bDay = document.querySelector('select[name="birthday_day"], #day');
                        var bYear = document.querySelector('select[name="birthday_year"], #year');
                        var isBirthdayPage = /what.?s your birthday|when.?s your birthday|date of birth|birthday|sinh nhật|ngày sinh/.test(pageText);
                        if(isBirthdayPage && (!bMonth || !bDay || !bYear)){
                            var visSelects = visibleInputs.filter(function(i){ return i.tagName === 'SELECT'; });
                            if(!bMonth) bMonth = visSelects.find(function(s){ return /month|tháng/.test(inputHint(s)) || (s.options && s.options.length >= 12 && s.options.length <= 14); }) || null;
                            if(!bDay) bDay = visSelects.find(function(s){ return s !== bMonth && (/day|ngày/.test(inputHint(s)) || (s.options && s.options.length >= 28 && s.options.length <= 33)); }) || null;
                            if(!bYear) bYear = visSelects.find(function(s){ return s !== bMonth && s !== bDay && (/year|năm/.test(inputHint(s)) || (s.options && s.options.length >= 40)); }) || null;
                        }
                        if(bMonth && isVisible(bMonth) && String(bMonth.value) !== String($m)){
                            return buildTypePlan('HUMAN_SELECT_VALUE', 'PERSONA', 'AI đang chọn tháng sinh...', bMonth, 'Tháng sinh', String($m));
                        }
                        if(bDay && isVisible(bDay) && String(bDay.value) !== String($d)){
                            return buildTypePlan('HUMAN_SELECT_VALUE', 'PERSONA', 'AI đang chọn ngày sinh...', bDay, 'Ngày sinh', String($d));
                        }
                        if(bYear && isVisible(bYear) && String(bYear.value) !== String($y)){
                            return buildTypePlan('HUMAN_SELECT_VALUE', 'PERSONA', 'AI đang chọn năm sinh...', bYear, 'Năm sinh', String($y));
                        }

                        var bDate = visibleInputs.find(function(i){ return i.type === 'date'; });
                        if(bDate){
                            var curYear = parseInt((bDate.value || '').slice(0, 4), 10);
                            if(!bDate.value || isNaN(curYear) || curYear >= 2015){
                                var iso = String($y) + '-' + String($m).padStart(2,'0') + '-' + String($d).padStart(2,'0');
                                return buildTypePlan('HUMAN_SELECT_VALUE', 'PERSONA', 'AI đang chọn ngày sinh...', bDate, 'Ngày sinh', iso);
                            }
                        }

                        var mmStr = String($m).padStart(2,'0');
                        var ddStr = String($d).padStart(2,'0');
                        var yyyyStr = String($y);
                        var formattedDobMmDd = mmStr + '/' + ddStr + '/' + yyyyStr;
                        var formattedDobDdMm = ddStr + '/' + mmStr + '/' + yyyyStr;
                        var bTextInp = visibleInputs.find(function(i){
                            return i.tagName === 'INPUT' && (i.type === 'text' || i.type === 'tel' || !i.type) &&
                                /birthday|birth|dob|ngày sinh|dd\/mm\/yyyy|mm\/dd\/yyyy|mmddyyyy|ddmmyyyy|format/i.test(inputHint(i));
                        });
                        if(!bTextInp && isBirthdayPage && (!bMonth || !isVisible(bMonth)) && !bDate){
                            var candidateDobInputs = visibleInputs.filter(function(i){
                                return i.tagName === 'INPUT' && (i.type === 'text' || i.type === 'tel' || i.type === 'number' || !i.type);
                            });
                            if(candidateDobInputs.length === 1){
                                bTextInp = candidateDobInputs[0];
                            } else if(candidateDobInputs.length >= 3){
                                var mBox = candidateDobInputs.find(function(i){ return /month|tháng|\bmm\b/i.test(inputHint(i)); }) || candidateDobInputs[0];
                                var dBox = candidateDobInputs.find(function(i){ return /day|ngày|\bdd\b/i.test(inputHint(i)); }) || candidateDobInputs[1];
                                var yBox = candidateDobInputs.find(function(i){ return /year|năm|yyyy/i.test(inputHint(i)); }) || candidateDobInputs[2];
                                if(mBox && !mBox.value) return buildTypePlan('HUMAN_TYPE_FIELD', 'PERSONA', 'AI đang nhập tháng sinh...', mBox, 'Tháng sinh', mmStr);
                                if(dBox && !dBox.value) return buildTypePlan('HUMAN_TYPE_FIELD', 'PERSONA', 'AI đang nhập ngày sinh...', dBox, 'Ngày sinh', ddStr);
                                if(yBox && !yBox.value) return buildTypePlan('HUMAN_TYPE_FIELD', 'PERSONA', 'AI đang nhập năm sinh...', yBox, 'Năm sinh', yyyyStr);
                            }
                        }
                        if(bTextInp && (!bTextInp.value || /(?:202[0-9]|201[5-9]|0\s*year)/i.test(String(bTextInp.value)))){
                            var dobHint = inputHint(bTextInp);
                            var useDdMm = /dd\s*\/\s*mm|ddmmyyyy|ngày\s*\/\s*tháng/i.test(dobHint);
                            return buildTypePlan('HUMAN_TYPE_FIELD', 'PERSONA', 'AI đang nhập ngày sinh...', bTextInp, 'Ngày sinh', useDdMm ? formattedDobDdMm : formattedDobMmDd);
                        }
                        var ageInp = visibleInputs.find(function(i){ return /\bage\b|tuổi/.test(inputHint(i)); });
                        if(ageInp && !ageInp.value){
                            return buildTypePlan('HUMAN_TYPE_FIELD', 'PERSONA', 'AI đang nhập tuổi...', ageInp, 'Tuổi', String($age));
                        }

                        // 6.5 Select your pronoun sheet
                        var hasPronounSheet = /select your pronoun|your pronoun is visible|chọn danh xưng|chọn đại từ|đại từ của bạn/i.test(pageText)
                            || (/wish her a happy birthday/i.test(pageText) && /wish him a happy birthday/i.test(pageText));
                        if(hasPronounSheet && ALLOW_TAP){
                            function isSinglePronounCandidate(txt){
                                if(!txt || txt.length > 110) return false;
                                if(/select your pronoun|visible to everyone|chọn danh xưng|chọn đại từ/i.test(txt)) return false;
                                var subCount = (/wish her/i.test(txt) ? 1 : 0) + (/wish him/i.test(txt) ? 1 : 0) + (/wish them/i.test(txt) ? 1 : 0);
                                var wordCount = (/\bshe\b/i.test(txt) ? 1 : 0) + (/\bhe\b/i.test(txt) ? 1 : 0) + (/\bthey\b/i.test(txt) ? 1 : 0);
                                return subCount <= 1 && wordCount <= 1;
                            }
                            function findPronounRow(titleRegex, subRegex){
                                var scopeRoots = Array.from(document.querySelectorAll('[role="dialog"], [aria-modal="true"], [role="presentation"]')).filter(isVisible);
                                var root = scopeRoots.length > 0 ? scopeRoots[scopeRoots.length - 1] : document;
                                var containers = Array.from(root.querySelectorAll('[role="button"], [role="option"], [role="menuitem"], [role="menuitemradio"], [role="radio"], [role="listitem"], button, li, label, a, [tabindex]')).filter(function(el){
                                    if(!isVisible(el) || isDisabledEl(el)) return false;
                                    var t = elementLabel(el);
                                    return isSinglePronounCandidate(t) && (subRegex.test(t) || titleRegex.test(t));
                                });
                                if(containers.length > 0){
                                    containers.sort(function(a, b){
                                        var ta = elementLabel(a), tb = elementLabel(b);
                                        var aSub = subRegex.test(ta) ? 0 : 1;
                                        var bSub = subRegex.test(tb) ? 0 : 1;
                                        if(aSub !== bSub) return aSub - bSub;
                                        return ta.length - tb.length;
                                    });
                                    return containers[0];
                                }
                                var leaves = Array.from(root.querySelectorAll('span, div, p')).filter(function(el){
                                    if(!isVisible(el)) return false;
                                    var t = elementLabel(el);
                                    return t.length > 0 && t.length <= 70 && isSinglePronounCandidate(t) && (subRegex.test(t) || titleRegex.test(t));
                                });
                                for(var k = 0; k < leaves.length; k++){
                                    var cur = leaves[k];
                                    var best = cur;
                                    for(var depth = 0; depth < 4 && cur && cur.parentElement; depth++){
                                        var parent = cur.parentElement;
                                        var pt = elementLabel(parent);
                                        if(isSinglePronounCandidate(pt)){ best = parent; cur = parent; } else { break; }
                                    }
                                    return best;
                                }
                                return null;
                            }
                            var sheRow = findPronounRow(/^(she|cô ấy|chị ấy)(\s|$)/i, /wish her a happy birthday|chúc cô ấy/i);
                            var heRow = findPronounRow(/^(he|anh ấy)(\s|$)/i, /wish him a happy birthday|chúc anh ấy/i);
                            var theyRow = findPronounRow(/^(they|họ)(\s|$)/i, /wish them a happy birthday|chúc họ/i);
                            var orderedPronouns = ($qGender === 'Female')
                                ? [{label:'She', el:sheRow}, {label:'They', el:theyRow}, {label:'He', el:heRow}]
                                : ($qGender === 'Male')
                                    ? [{label:'He', el:heRow}, {label:'They', el:theyRow}, {label:'She', el:sheRow}]
                                    : [{label:'They', el:theyRow}, {label:'She', el:sheRow}, {label:'He', el:heRow}];
                            var chosenPronoun = orderedPronouns.find(function(p){ return !!p.el; });
                            if(chosenPronoun && chosenPronoun.el){
                                return buildTapPlan('HUMAN_TAP_AND_ADVANCE', 'PERSONA', 'AI đang chọn "' + chosenPronoun.label + '" trong Select your pronoun...', chosenPronoun.el, 'PRONOUN_SELECTED');
                            }
                        }

                        // 7. Gender selection (supports hidden input[type=radio], role=radio rows, select, and Bloks cards)
                        function matchesTargetGenderText(rawTxt, wantedGender){
                            var t = String(rawTxt || '').replace(/\s+/g, ' ').trim();
                            if(!t) return false;
                            var isFemaleOpt = /\b(female|woman|girl|she)\b|\bnữ\b/i.test(t);
                            var isMaleOpt = /\b(male|man|boy|he)\b|\bnam\b/i.test(t) && !/\bfemale\b|\bnữ\b/i.test(t);
                            return (wantedGender === 'Female') ? isFemaleOpt : isMaleOpt;
                        }
                        function resolveRadioTapContainer(r){
                            if(!r) return null;
                            var lbl = (r.closest && r.closest('label, [role="radio"], [role="listitem"], li'))
                                || (r.id ? document.querySelector('label[for="' + r.id + '"]') : null);
                            if(lbl && isVisible(lbl)) return lbl;
                            var p = r.parentElement;
                            if(p && isVisible(p)){
                                var childRadios = p.querySelectorAll ? p.querySelectorAll('input[type="radio"]') : [];
                                if(childRadios.length <= 1) return p;
                            }
                            return isVisible(r) ? r : null;
                        }
                        function readRadioOptionText(r){
                            var lbl = (r.closest && r.closest('label, [role="radio"], [role="listitem"], li'))
                                || (r.id ? document.querySelector('label[for="' + r.id + '"]') : null);
                            if(lbl){
                                var lt = elementLabel(lbl);
                                if(lt) return lt;
                            }
                            if(r.parentElement){
                                var sibRadios = r.parentElement.querySelectorAll ? r.parentElement.querySelectorAll('input[type="radio"]') : [];
                                if(sibRadios.length <= 1){
                                    var pt = elementLabel(r.parentElement);
                                    if(pt) return pt;
                                }
                            }
                            return ((r.getAttribute && r.getAttribute('aria-label')) || r.value || '');
                        }
                        var genderRadios = Array.from(document.querySelectorAll('input[type="radio"]')).filter(function(i){
                            if(i.disabled) return false;
                            var hiddenAnc = i.closest && i.closest('[aria-hidden="true"], [hidden], [inert]');
                            if(hiddenAnc) return false;
                            if(!resolveRadioTapContainer(i)) return false;
                            if(i.name === 'sex' || /gender|sex|giới tính/i.test(inputHint(i))) return true;
                            return /\b(female|male|custom)\b|\b(nữ|nam|tùy chỉnh)\b/i.test(readRadioOptionText(i));
                        });
                        var ariaRadios = Array.from(document.querySelectorAll('[role="radio"]')).filter(isVisible);
                        var genderSelect = visibleSelects.find(function(s){
                            if(s.name === 'sex' || /gender|sex|giới tính/i.test(inputHint(s))) return true;
                            var optsTxt = Array.from(s.options || []).map(function(o){ return (o.text || ''); }).join(' ');
                            return /\bfemale\b|\bnữ\b/i.test(optsTxt) && /\bmale\b|\bnam\b/i.test(optsTxt);
                        });
                        var genderCards = Array.from(document.querySelectorAll(
                            'a, button, label, [role="button"], [role="option"], [role="listitem"], li, div[tabindex="0"], span[tabindex="0"]'
                        )).filter(function(el){
                            if(!isVisible(el) || isDisabledEl(el) || isBlockedAccountRecoveryTarget(el) || isBackOrDismissControl(el)) return false;
                            var t = elementLabel(el);
                            return t.length > 0 && t.length <= 60;
                        });
                        var hasFCard = genderCards.some(function(el){ return /^(female|nữ)(\b|\s|$)/i.test(elementLabel(el)); });
                        var hasMCard = genderCards.some(function(el){ return /^(male|nam)(\b|\s|$)/i.test(elementLabel(el)); });
                        var isGenderScreen = /what.?s your gender|choose.*gender|select.*gender|giới tính/i.test(pageText)
                            || (hasFCard && hasMCard)
                            || genderRadios.length >= 2
                            || !!genderSelect;
                        var isAnyGenderSelected = !isGenderScreen;

                        if(genderSelect){
                            var targetSexVal = ($qGender === 'Female') ? '1' : '2';
                            var matchedSexOpt = Array.from(genderSelect.options || []).find(function(o){
                                return matchesTargetGenderText(o.text, $qGender) || String(o.value) === targetSexVal;
                            });
                            if(matchedSexOpt && String(genderSelect.value) !== String(matchedSexOpt.value)){
                                return buildTypePlan('HUMAN_SELECT_VALUE', 'PERSONA', 'AI đang chọn giới tính ' + $qGender + '...', genderSelect, 'Giới tính', matchedSexOpt.value);
                            }
                            isAnyGenderSelected = !!(matchedSexOpt && String(genderSelect.value) === String(matchedSexOpt.value)) || !!String(genderSelect.value || '').trim();
                        } else if(genderRadios.length >= 2){
                            var anyRadioChecked = genderRadios.some(function(r){
                                var tc = resolveRadioTapContainer(r);
                                return !!r.checked || (tc && tc.getAttribute && tc.getAttribute('data-pv-gender-clicked') === '1');
                            });
                            isAnyGenderSelected = anyRadioChecked;
                            if(!anyRadioChecked){
                                var targetVal = ($qGender === 'Female') ? '1' : '2';
                                var matchRadio = genderRadios.find(function(r){ return matchesTargetGenderText(readRadioOptionText(r), $qGender); })
                                    || genderRadios.find(function(r){ return r.value === targetVal; })
                                    || genderRadios[($qGender === 'Female') ? 0 : Math.min(1, genderRadios.length - 1)];
                                if(matchRadio){
                                    var radioTapEl = resolveRadioTapContainer(matchRadio) || matchRadio;
                                    return buildTapPlan('HUMAN_TAP_AND_ADVANCE', 'PERSONA', 'AI đang chọn giới tính ' + $qGender + '...', radioTapEl, 'GENDER_SELECTED');
                                }
                            }
                        } else if(ariaRadios.length >= 2){
                            var resolvedAria = ariaRadios.map(function(r){
                                var ownTxt = elementLabel(r);
                                var cont = r.closest ? r.closest('label, [role="button"], [role="listitem"], li, [tabindex]') : null;
                                if(cont && cont.querySelectorAll('[role="radio"]').length > 1) cont = null;
                                if(!cont && r.parentElement && r.parentElement.querySelectorAll('[role="radio"]').length <= 1) cont = r.parentElement;
                                var tapEl = (cont && isVisible(cont)) ? cont : r;
                                var fullTxt = ownTxt || (cont ? elementLabel(cont) : '') || '';
                                return { radio: r, tapEl: tapEl, text: fullTxt };
                            });
                            var anyAriaSelected = resolvedAria.some(function(item){
                                return item.radio.getAttribute('aria-checked') === 'true'
                                    || item.tapEl.getAttribute('aria-checked') === 'true'
                                    || item.tapEl.getAttribute('data-pv-gender-clicked') === '1';
                            });
                            isAnyGenderSelected = anyAriaSelected;
                            if(!anyAriaSelected){
                                var matchAriaItem = resolvedAria.find(function(item){ return matchesTargetGenderText(item.text, $qGender); })
                                    || resolvedAria[($qGender === 'Female') ? 0 : Math.min(1, resolvedAria.length - 1)];
                                if(matchAriaItem){
                                    return buildTapPlan('HUMAN_TAP_AND_ADVANCE', 'PERSONA', 'AI đang chọn giới tính ' + $qGender + '...', matchAriaItem.tapEl, 'GENDER_SELECTED');
                                }
                            }
                        } else if(isGenderScreen){
                            var anyCardClicked = genderCards.some(function(el){
                                return el.getAttribute && (
                                    el.getAttribute('aria-checked') === 'true' ||
                                    el.getAttribute('aria-selected') === 'true' ||
                                    el.getAttribute('aria-pressed') === 'true' ||
                                    el.getAttribute('data-pv-gender-clicked') === '1'
                                );
                            });
                            isAnyGenderSelected = anyCardClicked;
                            if(!anyCardClicked){
                                var wantedCardRx = ($qGender === 'Female') ? /^(female|nữ)(\b|\s|$)/i : /^(male|nam)(\b|\s|$)/i;
                                var matchedCards = genderCards.filter(function(el){ return wantedCardRx.test(elementLabel(el)); });
                                matchedCards.sort(function(a, b){ return elementLabel(a).length - elementLabel(b).length; });
                                var gOpt = matchedCards[0] || null;
                                if(gOpt){
                                    return buildTapPlan('HUMAN_TAP_AND_ADVANCE', 'PERSONA', 'AI đang chọn giới tính ' + $qGender + '...', gOpt, 'GENDER_SELECTED');
                                }
                            }
                        }

                        // 8. Email field (never type email into mobile-only input)
                        function isMobileOnlyInput(i){
                            if(!i) return false;
                            var t = (i.type || '').toLowerCase();
                            var im = (i.getAttribute && i.getAttribute('inputmode') || '').toLowerCase();
                            var lbl = ((i.getAttribute && i.getAttribute('aria-label') || '') + ' ' + (i.placeholder || '') + ' ' + ((i.closest && i.closest('label') ? i.closest('label').innerText : '') || '')).toLowerCase();
                            if(t === 'email' || /email/.test(lbl)) return false;
                            return t === 'tel' || im === 'tel' || /mobile|phone|số điện thoại|di động/.test(lbl);
                        }
                        var emailInp = visibleInputs.find(function(i){
                            if(isMobileOnlyInput(i) || hasLoginUi) return false;
                            return i.type === 'email' || (!isAskingMobileScreen && /reg_email|email|contactpoint/.test(inputHint(i)));
                        });
                        if(!emailInp && !isAskingMobileScreen && /what.?s your email|email address|địa chỉ email/.test(pageText)){
                            emailInp = visibleInputs.find(function(i){ return i.tagName === 'INPUT' && i.type !== 'password' && !isMobileOnlyInput(i); });
                        }
                        if(emailInp && !emailInp.value){
                            return buildTypePlan('HUMAN_TYPE_FIELD', 'PERSONA', 'AI đang nhập Email từng ký tự...', emailInp, 'Email', $qEmail);
                        }

                        // 9. Password field
                        var passInp = visibleInputs.find(function(i){
                            return (i.type === 'password' || /reg_passwd|password|mật khẩu/.test(inputHint(i))) && !hasLoginUi;
                        });
                        if(passInp && !passInp.value){
                            return buildTypePlan('HUMAN_TYPE_FIELD', 'PERSONA', 'AI đang gõ Mật khẩu từng ký tự...', passInp, 'Mật khẩu', $qPass);
                        }
                    }

                    // 9.2 If visible fields (or gender screen) on the form are filled, tap Next!
                    var hasUnfilledTextOrPassword = visibleInputs.some(function(i){
                        if(i.type === 'hidden' || i.type === 'radio' || i.type === 'checkbox' || i.type === 'submit' || i.type === 'button' || i.type === 'search' || i.readOnly || i.disabled) return false;
                        return i.tagName !== 'SELECT' && !String(i.value || '').trim();
                    });
                    var hasGenderUiOnScreen = (typeof isGenderScreen !== 'undefined') ? isGenderScreen : false;
                    var hasGenderSatisfied = (typeof isAnyGenderSelected !== 'undefined') ? isAnyGenderSelected : true;
                    if((visibleInputs.length > 0 || hasGenderUiOnScreen) && !isAskingMobileScreen && !hasUnfilledTextOrPassword && hasGenderSatisfied){
                        var nextBtnAfterFill = findNextButton();
                        if(nextBtnAfterFill){
                            return buildTapPlan('HUMAN_TAP_AND_ADVANCE', 'PERSONA', 'AI đã điền xong — đang bấm "' + elementLabel(nextBtnAfterFill) + '"...', nextBtnAfterFill, 'FILLED_AND_NEXT');
                        }
                    }

                    // 9.5 Terms & Conditions / Mandatory Switches / "Agree to all"
                    function isToggleControlVisible(el){
                        if(isVisible(el)) return true;
                        var holder = el.closest ? el.closest('label, [role="listitem"], [role="switch"], div') : el.parentElement;
                        return holder ? isVisible(holder) : false;
                    }
                    var uncheckedTermsControls = Array.from(
                        document.querySelectorAll('input[type="checkbox"], [role="switch"], [role="checkbox"], [aria-checked="false"]')
                    ).filter(function(el){
                        if(!isToggleControlVisible(el)) return false;
                        if(el.tagName === 'INPUT') return !el.checked;
                        var checkedAttr = el.getAttribute('aria-checked');
                        return checkedAttr !== 'true';
                    });
                    var isTermsScreen = /terms and conditions|terms of service|agree to all|mandatory|điều khoản dịch vụ|đồng ý tất cả/.test(pageText);
                    var agreeToAllBtn = findClickable(/^(Agree to all|Select all|Accept all|Đồng ý tất cả|Chọn tất cả)$/i);
                    var rawAgreeSubmit = findClickableRaw(/^(I agree|Agree|Tôi đồng ý|Đồng ý)$/i, true);
                    var agreeSubmitDisabled = rawAgreeSubmit ? isDisabledEl(rawAgreeSubmit) : false;
                    var agreeAllGuardFresh = !window.__pvAgreeAllAt || (Date.now() - window.__pvAgreeAllAt > 2500);

                    if(ALLOW_TAP && (uncheckedTermsControls.length > 0 || (isTermsScreen && agreeToAllBtn && (agreeSubmitDisabled || window.__pvAgreeAllUrl !== window.location.href)))){
                        if(agreeToAllBtn && agreeAllGuardFresh){
                            window.__pvAgreeAllAt = Date.now();
                            window.__pvAgreeAllUrl = window.location.href;
                            return buildTapPlan('HUMAN_TAP_AND_ADVANCE', 'TAP_DRAG', 'AI đang chạm "Agree to all"...', agreeToAllBtn, 'TERMS_AGREE_ALL');
                        }
                        if(uncheckedTermsControls.length > 0){
                            var sw = uncheckedTermsControls[0];
                            var swTarget = (sw.tagName === 'INPUT' && !isVisible(sw) && sw.closest('label')) ? sw.closest('label') : sw;
                            return buildTapPlan('HUMAN_TAP_AND_ADVANCE', 'TAP_DRAG', 'AI đang bật công tắc điều khoản...', swTarget, 'TERMS_TOGGLED');
                        }
                    }

                    // 10. Save login info / Terms / Onboarding Skip / Next / Sign Up
                    if(ALLOW_TAP && ALLOW_SUBMIT){
                        var interstitialBtn = findClickable(/^(I agree|Agree|Sign Up|Save|Save info|Save your login info|Not now|Skip|Use Data|No thanks|Allow|OK|Confirm|Send code|Continue|Next|Đăng ký|Tôi đồng ý|Đồng ý|Lưu|Lúc khác|Bỏ qua|Không, cảm ơn|Xác nhận|Gửi mã|Tiếp|Tiếp theo|Tiếp tục)$/i);
                        if(interstitialBtn){
                            return buildTapPlan('HUMAN_TAP_AND_ADVANCE', 'TAP_DRAG', 'AI đang bấm "' + elementLabel(interstitialBtn) + '"...', interstitialBtn, 'NEXT_STEP');
                        }
                    }

                    return JSON.stringify({action:'IDLE_SCAN', stage:'TAP_DRAG', detail:'AI đang xem biểu mẫu trang web...'});
                } catch(err) {
                    return JSON.stringify({action:'ERROR', stage:'TAP_DRAG', detail:'AI DOM scan: ' + err.message});
                }
            })();
        """.trimIndent()
    }

    fun buildFocusOrCheckTargetJs(targetId: String, fieldLabel: String = ""): String {
        val qId = JSONObject.quote(targetId)
        val qField = JSONObject.quote(fieldLabel)
        return """
            (function(){
                try {
                    $JS_HELPERS
                    var tid = $qId;
                    var el = resolveTargetElementByTidOrHint(tid, $qField);
                    if(!el) return JSON.stringify({ found: false, alreadyFocused: false, xNorm: -1, yNorm: -1, tagName: '', inputType: '' });
                    var vhCheck = Math.max(1, window.innerHeight || 640);
                    var r0 = el.getBoundingClientRect();
                    var alreadyFocused = (document.activeElement === el);
                    if(r0.top < 24 || r0.bottom > vhCheck - 24){
                        try { el.scrollIntoView({behavior:'smooth', block:'center'}); } catch(_e){}
                    }
                    if(el.tagName === 'INPUT' || el.tagName === 'TEXTAREA' || el.tagName === 'SELECT'){
                        if(!alreadyFocused && el.tagName !== 'SELECT' && el.type !== 'date'){
                            try { el.dispatchEvent(new FocusEvent('focusin', {bubbles:true})); } catch(_e){}
                            try { el.focus(); } catch(_e){}
                        }
                    } else {
                        var act = document.activeElement;
                        if(act && (act.tagName === 'INPUT' || act.tagName === 'TEXTAREA')){
                            try { act.blur(); } catch(_e){}
                        }
                    }
                    var vw = Math.max(1, window.innerWidth || 360);
                    var vh = Math.max(1, window.innerHeight || 640);
                    var r = el.getBoundingClientRect();
                    var jx = 0.28 + ((Math.random() + Math.random()) * 0.5) * 0.44;
                    var jy = 0.30 + ((Math.random() + Math.random()) * 0.5) * 0.40;
                    var xNorm = r.width > 0 ? Math.max(0.03, Math.min(0.97, (r.left + r.width * jx) / vw)) : -1;
                    var yNorm = r.height > 0 ? Math.max(0.03, Math.min(0.97, (r.top + r.height * jy) / vh)) : -1;
                    return JSON.stringify({ found: true, alreadyFocused: alreadyFocused, xNorm: xNorm, yNorm: yNorm, tagName: String(el.tagName || ''), inputType: String(el.type || '') });
                } catch(e) {
                    return JSON.stringify({ found: false, alreadyFocused: false, xNorm: -1, yNorm: -1, tagName: '', inputType: '' });
                }
            })();
        """.trimIndent()
    }

    fun buildTypeSingleCharToTargetJs(
        targetId: String,
        fullValueSoFar: String,
        charStr: String,
        fieldLabel: String = ""
    ): String {
        val qId = JSONObject.quote(targetId)
        val qVal = JSONObject.quote(fullValueSoFar)
        val qChar = JSONObject.quote(charStr)
        val qField = JSONObject.quote(fieldLabel)
        return """
            (function(){
                try {
                    $JS_HELPERS
                    var tid = $qId;
                    var el = resolveTargetElementByTidOrHint(tid, $qField);
                    if(!el) return false;
                    if(document.activeElement !== el){
                        try { el.focus(); } catch(_e){}
                    }
                    var ch = String($qChar || '');
                    var code = ch.length === 1 ? ch.charCodeAt(0) : 0;
                    try { el.dispatchEvent(new KeyboardEvent('keydown', { key: ch, keyCode: code, which: code, bubbles: true, cancelable: true })); } catch(_e){}
                    var proto = (el.tagName === 'TEXTAREA' && window.HTMLTextAreaElement)
                        ? window.HTMLTextAreaElement.prototype
                        : window.HTMLInputElement.prototype;
                    var desc = Object.getOwnPropertyDescriptor(proto, 'value');
                    if(desc && desc.set){ desc.set.call(el, $qVal); } else { el.value = $qVal; }
                    if(el._valueTracker){ try { el._valueTracker.setValue(''); } catch(_e){} }
                    try {
                        if(typeof InputEvent !== 'undefined'){
                            el.dispatchEvent(new InputEvent('beforeinput', { data: ch, inputType: 'insertText', bubbles: true, cancelable: true }));
                            el.dispatchEvent(new InputEvent('input', { data: ch, inputType: 'insertText', bubbles: true, cancelable: true }));
                        } else {
                            el.dispatchEvent(new Event('input', { bubbles: true, cancelable: true }));
                        }
                    } catch(_ie) {
                        el.dispatchEvent(new Event('input', { bubbles: true, cancelable: true }));
                    }
                    var holdMs = 16 + Math.floor(Math.random() * 24);
                    setTimeout(function(){
                        try { el.dispatchEvent(new KeyboardEvent('keyup', { key: ch, keyCode: code, which: code, bubbles: true, cancelable: true })); } catch(_e){}
                    }, holdMs);
                    return true;
                } catch(e) {
                    return false;
                }
            })();
        """.trimIndent()
    }

    fun buildFinishFieldTypingJs(targetId: String, fieldLabel: String = ""): String {
        val qId = JSONObject.quote(targetId)
        val qField = JSONObject.quote(fieldLabel)
        return """
            (function(){
                try {
                    $JS_HELPERS
                    var tid = $qId;
                    var el = resolveTargetElementByTidOrHint(tid, $qField);
                    if(!el) return false;
                    el.dispatchEvent(new Event('change', { bubbles: true, cancelable: true }));
                    return true;
                } catch(e) {
                    return false;
                }
            })();
        """.trimIndent()
    }

    fun buildReadTargetValueJs(targetId: String, fieldLabel: String = ""): String {
        val qId = JSONObject.quote(targetId)
        val qField = JSONObject.quote(fieldLabel)
        return """
            (function(){
                try {
                    $JS_HELPERS
                    var tid = $qId;
                    var el = resolveTargetElementByTidOrHint(tid, $qField);
                    if(!el) return '';
                    return String(el.value || '');
                } catch(e) {
                    return '';
                }
            })();
        """.trimIndent()
    }

    fun buildSetSelectOrDateValueJs(targetId: String, value: String, fieldLabel: String = ""): String {
        val qId = JSONObject.quote(targetId)
        val qVal = JSONObject.quote(value)
        val qField = JSONObject.quote(fieldLabel)
        return """
            (function(){
                try {
                    $JS_HELPERS
                    var tid = $qId;
                    var el = resolveTargetElementByTidOrHint(tid, $qField);
                    if(!el) return false;
                    setNative(el, $qVal);
                    return true;
                } catch(e) {
                    return false;
                }
            })();
        """.trimIndent()
    }

    fun buildClickTargetByIdJs(targetId: String): String {
        val qId = JSONObject.quote(targetId)
        return """
            (function(){
                try {
                    $JS_HELPERS
                    var tid = $qId;
                    var el = document.querySelector('[data-pv-human-target="' + tid + '"]');
                    if(!el || isBlockedRecoveryNode(el)) return false;
                    return smartClick(el);
                } catch(e) {
                    return false;
                }
            })();
        """.trimIndent()
    }

    fun buildVerifySafeTapCoordsJs(targetId: String, xNorm: Float, yNorm: Float): String {
        val qId = JSONObject.quote(targetId)
        return """
            (function(){
                try {
                    $JS_HELPERS
                    var tid = $qId;
                    var el = document.querySelector('[data-pv-human-target="' + tid + '"]');
                    if(!el || isBlockedRecoveryNode(el) || isBackOrDismissControl(el)) return false;
                    var vw = Math.max(1, window.innerWidth || 360);
                    var vh = Math.max(1, window.innerHeight || 640);
                    var px = Math.round(vw * $xNorm);
                    var py = Math.round(vh * $yNorm);
                    var hit = document.elementFromPoint(px, py);
                    if(!hit || isBlockedRecoveryNode(hit) || isBackOrDismissControl(hit)) return false;
                    var hitBtn = hit.closest ? (hit.closest('a, button, [role="button"], [role="link"], [tabindex]') || hit) : hit;
                    if(isBlockedRecoveryNode(hitBtn) || isBackOrDismissControl(hitBtn)) return false;
                    return el === hit || el.contains(hit) || hit.contains(el);
                } catch(e) {
                    return false;
                }
            })();
        """.trimIndent()
    }

    fun buildEnsureTargetClickedAfterTouchJs(targetId: String, actionTag: String): String {
        val qId = JSONObject.quote(targetId)
        val qTag = JSONObject.quote(actionTag)
        return """
            (function(){
                try {
                    $JS_HELPERS
                    var tid = $qId;
                    var el = document.querySelector('[data-pv-human-target="' + tid + '"]');
                    if(!el) return true; // DOM already navigated/removed element after native MotionEvent tap
                    if($qTag === 'GENDER_SELECTED'){
                        var radio = el.tagName === 'INPUT' ? el : (el.querySelector && el.querySelector('input[type="radio"]'));
                        if(!radio && el.getAttribute && el.getAttribute('for')){
                            radio = document.getElementById(el.getAttribute('for'));
                        }
                        if(!radio && el.parentElement){
                            var sibRadios = Array.from(el.parentElement.querySelectorAll('input[type="radio"]'));
                            if(sibRadios.length === 1) radio = sibRadios[0];
                        }
                        try { el.setAttribute('data-pv-gender-clicked', '1'); } catch(_e){}
                        if(radio && radio.checked) return true;
                        var ariaChecked = el.getAttribute && el.getAttribute('aria-checked');
                        var ariaSelected = el.getAttribute && el.getAttribute('aria-selected');
                        var ariaPressed = el.getAttribute && el.getAttribute('aria-pressed');
                        if(ariaChecked === 'true' || ariaSelected === 'true' || ariaPressed === 'true') return true;
                        if(radio || ariaChecked === 'false' || ariaSelected === 'false'){
                            smartClick(el);
                            if(radio && !radio.checked && radio !== el){
                                try { smartClick(radio); } catch(_e){}
                            }
                        }
                        return true;
                    }
                    if($qTag === 'PRONOUN_SELECTED'){
                        var modalTxt = ((document.body && document.body.innerText) ? document.body.innerText : '').toLowerCase();
                        if(/select your pronoun|your pronoun is visible|chọn danh xưng|chọn đại từ/i.test(modalTxt) && isVisible(el)){
                            smartClick(el);
                            try {
                                var inner = el.querySelector && el.querySelector('span, div, p');
                                if(inner && inner !== el) inner.click();
                            } catch(_e){}
                        }
                        return true;
                    }
                    if($qTag === 'TERMS_TOGGLED'){
                        var cb = el.tagName === 'INPUT' ? el : (el.querySelector && el.querySelector('input[type="checkbox"]'));
                        if(cb && cb.checked) return true;
                        if(el.getAttribute && el.getAttribute('aria-checked') === 'true') return true;
                        smartClick(el);
                        return true;
                    }
                    if($qTag === 'SWITCH_TO_EMAIL'){
                        var bodyTxt = ((document.body && document.body.innerText) ? document.body.innerText : '').toLowerCase();
                        var alreadyEmail = !!document.querySelector('input[type="email"]')
                            || /what.?s your email|enter.*email address|địa chỉ email của bạn/.test(bodyTxt);
                        if(!alreadyEmail && isVisible(el)){
                            smartClick(el);
                        }
                        return true;
                    }
                    if($qTag === 'CLICKED_CREATE'){
                        var curPath = (window.location && window.location.pathname ? window.location.pathname : '').toLowerCase();
                        var curTxt = ((document.body && document.body.innerText) ? document.body.innerText : '').toLowerCase();
                        var onRegNow = /\/reg|\/r\.php|create_account|signup|\/nt\/screen/.test(curPath)
                            || /what.?s your name|get started|what.?s your birthday|what.?s your mobile|what.?s your email|tên bạn là gì/.test(curTxt);
                        if(!onRegNow && isVisible(el)){
                            smartClick(el);
                        }
                        return true;
                    }
                    if($qTag === 'CLICKED_GET_STARTED'){
                        var splashTxt = ((document.body && document.body.innerText) ? document.body.innerText : '').toLowerCase();
                        var hasNextInputs = Array.from(document.querySelectorAll('input, select, [role="radio"], [role="switch"], [role="checkbox"]')).some(isVisible);
                        var onNextRegForm = hasNextInputs || /what.?s your name|enter your name|what.?s your birthday|when.?s your birthday|what.?s your gender|what.?s your mobile|what.?s your email|create a password|tên bạn là gì/.test(splashTxt);
                        if(!onNextRegForm && isSplashButtonActiveAndVisible(el)){
                            smartClick(el);
                        }
                        return true;
                    }
                    if($qTag === 'INCORRECT_PWD_TRY_AGAIN'){
                        if(isVisible(el)){
                            smartClick(el);
                        }
                        return true;
                    }
                    if($qTag === 'FILLED_AND_NEXT' || $qTag === 'NEXT_STEP'){
                        var btnLbl = ((el.innerText || el.textContent || el.value || el.getAttribute('aria-label') || '') + '').replace(/\s+/g, ' ').trim();
                        var pageTxt = ((document.body && document.body.innerText) ? document.body.innerText : '').toLowerCase();
                        var isBusy = /creating your account|setting up your account|just a moment|almost done|đang tạo tài khoản|vui lòng đợi/.test(pageTxt)
                            || el.getAttribute('aria-busy') === 'true'
                            || !!document.querySelector('[role="progressbar"], [aria-busy="true"]');
                        var isSensitiveSubmit = /^(i agree|agree|sign up|create account|đăng ký|tôi đồng ý|đồng ý|next|continue|tiếp|tiếp tục)$/i.test(btnLbl);
                        if(!isBusy && !isSensitiveSubmit && el.isConnected && isVisible(el) && !isDisabledEl(el)){
                            smartClick(el);
                        }
                        return true;
                    }
                    return true;
                } catch(e) {
                    return false;
                }
            })();
        """.trimIndent()
    }

    fun buildClearTargetInputJs(targetId: String, fieldLabel: String = ""): String {
        val qId = JSONObject.quote(targetId)
        val qField = JSONObject.quote(fieldLabel)
        return """
            (function(){
                try {
                    $JS_HELPERS
                    var tid = $qId;
                    var el = resolveTargetElementByTidOrHint(tid, $qField);
                    if(!el) return false;
                    applyNativeInputValue(el, '');
                    el.dispatchEvent(new Event('input', { bubbles: true, cancelable: true }));
                    el.dispatchEvent(new Event('change', { bubbles: true, cancelable: true }));
                    return true;
                } catch(e) {
                    return false;
                }
            })();
        """.trimIndent()
    }

    fun buildLocateCaptchaTargetAndSubmitJs(): String = """
        (function(){
            try {
                $JS_HELPERS
                function markT(el){
                    if(!el) return '';
                    var existing = el.getAttribute && el.getAttribute('data-pv-human-target');
                    if(existing) return existing;
                    window.__pvTargetSeq = (window.__pvTargetSeq || 0) + 1;
                    var id = 'pv_h_' + window.__pvTargetSeq;
                    try { el.setAttribute('data-pv-human-target', id); } catch(_e){}
                    return id;
                }
                var inputs = Array.from(document.querySelectorAll('input')).filter(isVisible);
                var inp = document.querySelector('input[name*="captcha" i], input[id*="captcha" i], input[name*="security" i], input[name*="answer" i], input[name*="digit" i], input[name*="number" i]')
                    || inputs.find(function(i){
                        if(i.type === 'hidden' || i.type === 'password' || i.type === 'email' || i.type === 'search' || i.type === 'checkbox' || i.type === 'radio' || i.type === 'submit' || i.type === 'button' || i.type === 'file') return false;
                        return /captcha|character|security|code|text|number|digit|numeric|answer|ký tự|mã|số/i.test((i.name||'') + ' ' + (i.id||'') + ' ' + (i.getAttribute('aria-label')||'') + ' ' + (i.placeholder||'') + ' ' + (i.getAttribute('inputmode')||''));
                    })
                    || inputs.find(function(i){
                        return (i.type === 'text' || i.type === 'number' || i.type === 'tel' || !i.type);
                    });
                if(!inp){
                    return JSON.stringify({ found: false });
                }
                var inpCoords = elementViewportCoords(inp);
                var inpTid = markT(inp);

                var btns = Array.from(document.querySelectorAll('button, div[role="button"], span[role="button"], input[type="submit"], a[role="button"]')).filter(function(b){
                    return isVisible(b) && !isDisabledEl(b) && !isBlockedRecoveryNode(b) && !isBackOrDismissControl(b);
                });
                var submitBtn = btns.find(function(b){
                    var lbl = ((b.innerText || b.textContent || b.value || b.getAttribute('aria-label') || '') + '').replace(/\s+/g, ' ').trim();
                    return /^(Continue|Submit|Next|Verify|Confirm|Check|Tiếp|Tiếp theo|Tiếp tục|Gửi|Xác nhận|Xác minh)$/i.test(lbl);
                }) || document.querySelector('button[type="submit"], input[type="submit"]');
                var subCoords = submitBtn ? elementViewportCoords(submitBtn) : { xNorm: -1, yNorm: -1, needsScroll: false };
                var subTid = submitBtn ? markT(submitBtn) : '';
                var subLbl = submitBtn ? ((submitBtn.innerText || submitBtn.textContent || submitBtn.value || submitBtn.getAttribute('aria-label') || '') + '').replace(/\s+/g, ' ').trim() : '';

                return JSON.stringify({
                    found: true,
                    targetId: inpTid,
                    tapXNorm: inpCoords.xNorm,
                    tapYNorm: inpCoords.yNorm,
                    needsScrollWait: inpCoords.needsScroll,
                    isNumericHint: (inp.type === 'number' || inp.type === 'tel' || (inp.getAttribute('inputmode')||'').toLowerCase() === 'numeric' || inp.maxLength === 6 || /\b(6|six)\s*(digit|number|số)\b/i.test((document.body && document.body.innerText) || '')),
                    submitTargetId: subTid,
                    submitXNorm: subCoords.xNorm,
                    submitYNorm: subCoords.yNorm,
                    submitLabel: subLbl
                });
            } catch(e) {
                return JSON.stringify({ found: false });
            }
        })();
    """.trimIndent()

    fun buildClickRefreshCaptchaJs(): String = """
        (function(){
            try {
                $JS_HELPERS
                var controls = Array.from(document.querySelectorAll('a, button, [role="button"], [role="link"]')).filter(function(el){
                    return isVisible(el) && !isDisabledEl(el) && !isBlockedRecoveryNode(el) && !isBackOrDismissControl(el);
                });
                var refreshCtrl = controls.find(function(el){
                    var lbl = ((el.innerText || el.textContent || el.getAttribute('aria-label') || el.getAttribute('title') || '') + '').replace(/\s+/g, ' ').trim();
                    return /\b(try another|another text|another image|new code|reload|refresh|mã khác|ảnh khác|thử mã khác|tải lại)\b/i.test(lbl);
                });
                if(!refreshCtrl) return false;
                return smartClick(refreshCtrl);
            } catch(e) {
                return false;
            }
        })();
    """.trimIndent()

    fun buildSetSilentCaptchaAudioJs(silent: Boolean): String = """
        (function(){
            try {
                window.__pvSilentCaptchaAudio = ${if (silent) "true" else "false"};
                var list = Array.from(document.querySelectorAll('audio'));
                for(var i = 0; i < list.length; i++){
                    var el = list[i];
                    if(${if (silent) "true" else "false"}){
                        if(el.__pvOrigMuted === undefined) el.__pvOrigMuted = !!el.muted;
                        if(el.__pvOrigVol === undefined) el.__pvOrigVol = (typeof el.volume === 'number' ? el.volume : 1);
                        el.muted = true;
                        el.volume = 0;
                    } else {
                        if(el.__pvOrigMuted !== undefined) el.muted = el.__pvOrigMuted;
                        if(el.__pvOrigVol !== undefined) el.volume = el.__pvOrigVol;
                    }
                }
                return true;
            } catch(e) {
                return false;
            }
        })();
    """.trimIndent()

    fun buildInstallAudioCaptchaHookJs(): String = """
        (function(){
            try {
                window.__pvAudioCaptures = window.__pvAudioCaptures || [];
                if(window.__pvSilentCaptchaAudio === undefined) window.__pvSilentCaptchaAudio = false;
                if(window.__pvAudioHooked) return true;
                window.__pvAudioHooked = true;

                var AUDIO_URL_RX = /tfbimageaudio|captcha[^?#]*audio|audio[^?#]*captcha|getaudio|audio_challenge|recaptcha\/api2\/payload|[?&](?:mime|type|format)=audio|\.(?:mp3|wav|ogg|m4a|aac|opus)(?:[?#]|$)|^data:audio\//i;
                var HEAR_CTRL_RX = /\b(hear this code|hear the code|hear audio|listen to the code|listen to audio|audio challenge|play audio|audio version|nghe mã này|nghe mã|nghe âm thanh|phiên bản âm thanh|đọc mã)\b/i;

                function notifyBridgeCaptured(urlHint, mime, b64){
                    try {
                        var bridge = window.__pvAndroidAudioBridge;
                        if(!bridge || !bridge.onInPlaceAudioCaptured) return;
                        var now = Date.now();
                        var key = String(urlHint || '') + '|' + (b64 ? String(b64).length : 0);
                        if(window.__pvLastBridgeCapKey === key && (now - (window.__pvLastBridgeCapTs || 0)) < 1200) return;
                        window.__pvLastBridgeCapKey = key;
                        window.__pvLastBridgeCapTs = now;
                        bridge.onInPlaceAudioCaptured(String(urlHint || ''), String(mime || ''), String(b64 || ''));
                    } catch(_b){}
                }

                function notifyBridgeLinkClicked(href){
                    try {
                        var bridge = window.__pvAndroidAudioBridge;
                        if(!bridge || !bridge.onInPlaceAudioLinkClicked) return;
                        var now = Date.now();
                        var key = String(href || '');
                        if(window.__pvLastBridgeClickKey === key && (now - (window.__pvLastBridgeClickTs || 0)) < 1200) return;
                        window.__pvLastBridgeClickKey = key;
                        window.__pvLastBridgeClickTs = now;
                        bridge.onInPlaceAudioLinkClicked(key);
                    } catch(_b){}
                }

                function pushAudioCapture(url, mime, b64){
                    try {
                        var list = window.__pvAudioCaptures || [];
                        list.push({
                            url: String(url || ''),
                            mimeType: String(mime || ''),
                            b64Data: String(b64 || ''),
                            ts: Date.now()
                        });
                        if(list.length > 10) list.shift();
                        window.__pvAudioCaptures = list;
                    } catch(_e){}
                }

                function blobToCapture(blob, urlHint){
                    try {
                        if(!blob || blob.size < 400 || blob.size > 12000000) return;
                        var reader = new FileReader();
                        reader.onloadend = function(){
                            var res = String(reader.result || '');
                            var comma = res.indexOf(',');
                            if(comma > 0){
                                var header = res.slice(0, comma);
                                var mimeMatch = /data:([^;]+)/i.exec(header);
                                var mime = (mimeMatch && mimeMatch[1]) ? mimeMatch[1] : (blob.type || 'audio/mpeg');
                                var b64 = res.slice(comma + 1);
                                pushAudioCapture(urlHint, mime, b64);
                                notifyBridgeCaptured(urlHint, mime, b64);
                            }
                        };
                        reader.readAsDataURL(blob);
                    } catch(_e){}
                }

                function captureUrlIfAudio(urlHint, mimeHint){
                    var u = String(urlHint || '').trim();
                    if(!u) return;
                    if(u.indexOf('data:audio') === 0){
                        var comma = u.indexOf(',');
                        if(comma > 0){
                            var hm = /data:([^;]+)/i.exec(u.slice(0, comma));
                            var dmime = hm ? hm[1] : 'audio/mpeg';
                            var db64 = u.slice(comma + 1);
                            pushAudioCapture(u.slice(0, 64), dmime, db64);
                            notifyBridgeCaptured(u.slice(0, 64), dmime, db64);
                            return;
                        }
                    }
                    pushAudioCapture(u, mimeHint || '', '');
                    try {
                        if(window.fetch){
                            window.fetch(u, { credentials: 'include' }).then(function(resp){
                                if(!resp || !resp.ok){
                                    notifyBridgeCaptured(u, mimeHint || '', '');
                                    return null;
                                }
                                return resp.blob();
                            }).then(function(blob){
                                if(blob){
                                    blobToCapture(blob, u);
                                }
                            }).catch(function(){
                                notifyBridgeCaptured(u, mimeHint || '', '');
                            });
                        } else {
                            notifyBridgeCaptured(u, mimeHint || '', '');
                        }
                    } catch(_e){
                        notifyBridgeCaptured(u, mimeHint || '', '');
                    }
                }
                window.__pvCaptureAudioUrl = captureUrlIfAudio;

                function applySilentIfNeeded(mediaEl){
                    try {
                        if(window.__pvSilentCaptchaAudio && mediaEl){
                            mediaEl.muted = true;
                            mediaEl.volume = 0;
                        }
                    } catch(_e){}
                }

                // Intercept capture-phase clicks on <a href="...audio..."> or target=_blank Hear controls so WebView stays on the CAPTCHA page
                document.addEventListener('click', function(e){
                    try {
                        var t = e && e.target ? e.target : null;
                        var anchor = (t && t.closest) ? t.closest('a[href]') : null;
                        if(!anchor) return;
                        var rawAttrHref = String(anchor.getAttribute('href') || '').trim();
                        if(!rawAttrHref || rawAttrHref === '#' || rawAttrHref.indexOf('javascript:') === 0) return;
                        var absHref = String(anchor.href || rawAttrHref).trim();
                        var lbl = ((anchor.innerText || anchor.textContent || anchor.getAttribute('aria-label') || '') + '').replace(/\s+/g, ' ').trim();
                        var isAudioHref = AUDIO_URL_RX.test(absHref) || /^(?:blob:|data:audio\/)/i.test(absHref);
                        var isExternalHearBlank = HEAR_CTRL_RX.test(lbl) && ((anchor.getAttribute('target') || '').toLowerCase() === '_blank' || anchor.hasAttribute('download'));
                        if(isAudioHref || isExternalHearBlank){
                            e.preventDefault();
                            e.stopPropagation();
                            if(e.stopImmediatePropagation) e.stopImmediatePropagation();
                            if(anchor.getAttribute('target') === '_blank') anchor.removeAttribute('target');
                            captureUrlIfAudio(absHref, '');
                            notifyBridgeLinkClicked(absHref);
                        }
                    } catch(_ce){}
                }, true);

                if(window.open && !window.__pvWindowOpenWrapped){
                    window.__pvWindowOpenWrapped = true;
                    var origWindowOpen = window.open;
                    window.open = function(url){
                        try {
                            var u = String(url || '').trim();
                            if(AUDIO_URL_RX.test(u) || /^(?:blob:|data:audio\/)/i.test(u)){
                                captureUrlIfAudio(u, '');
                                notifyBridgeLinkClicked(u);
                                return null;
                            }
                        } catch(_we){}
                        return origWindowOpen.apply(this, arguments);
                    };
                }

                if(window.HTMLMediaElement && HTMLMediaElement.prototype){
                    if(HTMLMediaElement.prototype.play){
                        var origPlay = HTMLMediaElement.prototype.play;
                        HTMLMediaElement.prototype.play = function(){
                            try {
                                applySilentIfNeeded(this);
                                var srcEl = this.querySelector ? this.querySelector('source') : null;
                                var srcUrl = this.currentSrc || this.src || (srcEl ? srcEl.src : '') || '';
                                if(srcUrl) captureUrlIfAudio(srcUrl, (srcEl && srcEl.type) ? srcEl.type : '');
                            } catch(_e){}
                            return origPlay.apply(this, arguments);
                        };
                    }
                    if(HTMLMediaElement.prototype.load){
                        var origLoad = HTMLMediaElement.prototype.load;
                        HTMLMediaElement.prototype.load = function(){
                            try {
                                applySilentIfNeeded(this);
                                var srcEl = this.querySelector ? this.querySelector('source') : null;
                                var srcUrl = this.currentSrc || this.src || (srcEl ? srcEl.src : '') || '';
                                if(srcUrl) captureUrlIfAudio(srcUrl, (srcEl && srcEl.type) ? srcEl.type : '');
                            } catch(_e){}
                            return origLoad.apply(this, arguments);
                        };
                    }
                }

                if(window.Audio){
                    var OrigAudio = window.Audio;
                    var WrappedAudio = function(src){
                        var inst = src !== undefined ? new OrigAudio(src) : new OrigAudio();
                        try {
                            applySilentIfNeeded(inst);
                            if(src) captureUrlIfAudio(src, '');
                            inst.addEventListener('play', function(){
                                applySilentIfNeeded(inst);
                                var s = inst.currentSrc || inst.src || src || '';
                                if(s) captureUrlIfAudio(s, '');
                            }, false);
                        } catch(_e){}
                        return inst;
                    };
                    WrappedAudio.prototype = OrigAudio.prototype;
                    window.Audio = WrappedAudio;
                }

                var AudioCtxCtor = window.AudioContext || window.webkitAudioContext;
                if(AudioCtxCtor && AudioCtxCtor.prototype && AudioCtxCtor.prototype.decodeAudioData){
                    var origDecodeAudio = AudioCtxCtor.prototype.decodeAudioData;
                    AudioCtxCtor.prototype.decodeAudioData = function(audioData){
                        try {
                            if(audioData && audioData.byteLength >= 400 && audioData.byteLength <= 12000000){
                                var copyBuf = audioData.slice(0);
                                blobToCapture(new Blob([copyBuf], { type: 'audio/mpeg' }), 'webaudio://decodeAudioData');
                            }
                        } catch(_e){}
                        return origDecodeAudio.apply(this, arguments);
                    };
                }

                if(window.URL && URL.createObjectURL){
                    var origObjUrl = URL.createObjectURL;
                    URL.createObjectURL = function(obj){
                        var outUrl = origObjUrl.apply(this, arguments);
                        try {
                            var tp = obj && obj.type ? String(obj.type).toLowerCase() : '';
                            if(obj instanceof Blob && (tp.indexOf('audio') !== -1 || (obj.size >= 1500 && obj.size <= 4000000 && /captcha|hear|audio|code/i.test((document.body && document.body.innerText) || '')))){
                                blobToCapture(obj, outUrl);
                            }
                        } catch(_e){}
                        return outUrl;
                    };
                }

                if(window.fetch){
                    var origFetch = window.fetch;
                    window.fetch = function(input, init){
                        var reqUrl = (typeof input === 'string') ? input : ((input && input.url) ? input.url : '');
                        return origFetch.apply(this, arguments).then(function(resp){
                            try {
                                var ct = (resp && resp.headers && resp.headers.get) ? String(resp.headers.get('content-type') || '').toLowerCase() : '';
                                if(ct.indexOf('audio/') !== -1 || /captcha.*audio|audio.*captcha|tfbimageaudio|getaudio|captcha\/audio|recaptcha\/api2\/payload/i.test(reqUrl) || (ct.indexOf('octet-stream') !== -1 && /audio|captcha/i.test(reqUrl))){
                                    resp.clone().blob().then(function(b){ blobToCapture(b, reqUrl); }).catch(function(){});
                                }
                            } catch(_e){}
                            return resp;
                        });
                    };
                }

                if(window.XMLHttpRequest && XMLHttpRequest.prototype){
                    var origOpen = XMLHttpRequest.prototype.open;
                    var origSend = XMLHttpRequest.prototype.send;
                    XMLHttpRequest.prototype.open = function(method, url){
                        try { this.__pvReqUrl = String(url || ''); } catch(_e){}
                        return origOpen.apply(this, arguments);
                    };
                    XMLHttpRequest.prototype.send = function(){
                        try {
                            this.addEventListener('load', function(){
                                try {
                                    var ct = String(this.getResponseHeader('content-type') || '').toLowerCase();
                                    var u = String(this.__pvReqUrl || this.responseURL || '');
                                    if(ct.indexOf('audio/') !== -1 || /captcha.*audio|audio.*captcha|tfbimageaudio|getaudio|captcha\/audio/i.test(u) || (ct.indexOf('octet-stream') !== -1 && /audio|captcha/i.test(u))){
                                        if(this.response instanceof Blob){
                                            blobToCapture(this.response, u);
                                        } else if(this.response instanceof ArrayBuffer){
                                            blobToCapture(new Blob([this.response], { type: ct || 'audio/mpeg' }), u);
                                        }
                                    }
                                } catch(_e){}
                            });
                        } catch(_e){}
                        return origSend.apply(this, arguments);
                    };
                }

                // Capture any <audio> already in DOM
                try {
                    var preAudios = Array.from(document.querySelectorAll('audio, audio source'));
                    for(var k = 0; k < preAudios.length; k++){
                        var pa = preAudios[k];
                        var pSrc = pa.currentSrc || pa.src || '';
                        if(pSrc) captureUrlIfAudio(pSrc, pa.type || '');
                    }
                } catch(_e){}

                return true;
            } catch(e) {
                return false;
            }
        })();
    """.trimIndent()

    fun buildDetectBackgroundAudioCaptchaReadyJs(): String = """
        (function(){
            try {
                $JS_HELPERS
                var pageText = ((document.body && document.body.innerText) ? document.body.innerText : '').toLowerCase();
                var hasExplicitSliderText = /slide to verify|drag the slider|drag the puzzle|kéo để xác minh|ghép hình|slide right/i.test(pageText)
                    || !!document.querySelector('[class*="slider" i][class*="captcha" i], [class*="puzzle" i], [id*="captcha" i] [role="slider"]');
                var isExplicitEmailOrSmsOtp = /we sent a.*code|we sent an email|check your email|sent to .*@|confirmation code.*email|approvals_code|one-time-code|đã gửi mã|kiểm tra email/.test(pageText)
                    || !!document.querySelector('input[name="approvals_code"], input[name="conf_code"], input[autocomplete="one-time-code"]');
                if(hasExplicitSliderText || isExplicitEmailOrSmsOtp){
                    return JSON.stringify({ ready: false });
                }

                var visibleInputs = Array.from(document.querySelectorAll('input')).filter(isVisible);
                var captchaInp = visibleInputs.find(function(i){
                    if(i.type === 'hidden' || i.type === 'password' || i.type === 'email' || i.type === 'search' || i.type === 'checkbox' || i.type === 'radio' || i.type === 'submit' || i.type === 'button' || i.type === 'file') return false;
                    return /captcha|character|security|code|text|number|digit|numeric|answer|ký tự|mã|số/i.test((i.name||'') + ' ' + (i.id||'') + ' ' + (i.getAttribute('aria-label')||'') + ' ' + (i.placeholder||'') + ' ' + (i.getAttribute('inputmode')||''));
                }) || null;

                var hasHearText = /\b(hear this code|hear the code|hear audio|listen to the code|audio challenge|play audio|nghe mã này|nghe mã|nghe âm thanh)\b/i.test(pageText);
                var hasAudioEl = !!document.querySelector('audio, audio source');
                var hasCaptchaImg = !!document.querySelector('img[src*="captcha" i], img[alt*="captcha" i], canvas[class*="captcha" i], [id*="captcha" i] img, [class*="captcha" i] img');
                var hasCaptchaHint = hasHearText || hasAudioEl || hasCaptchaImg || !!document.querySelector('input[name*="captcha" i], input[id*="captcha" i], input[name*="security" i]')
                    || /confirm you.?re human|enter the text from the image|enter the characters|enter the numbers?|type the numbers?|enter the digits?|security check|security code|captcha|xác nhận bạn là người thật|nhập các số|nhập dãy số|nhập 6 số|mã bảo mật/.test(pageText);

                if(!hasCaptchaHint) return JSON.stringify({ ready: false });

                if(!captchaInp){
                    captchaInp = visibleInputs.find(function(i){
                        return (i.type === 'text' || i.type === 'number' || i.type === 'tel' || !i.type);
                    }) || null;
                }
                if(!captchaInp || String(captchaInp.value || '').trim().length > 0){
                    return JSON.stringify({ ready: false });
                }

                var expectSixDigits = (captchaInp.type === 'number' || captchaInp.type === 'tel' || (captchaInp.getAttribute('inputmode')||'').toLowerCase() === 'numeric' || captchaInp.maxLength === 6 || /\b(6|six)\s*(digit|digits|number|numbers|số)\b|nhập các số|enter the numbers/.test(pageText));
                var audioNode = document.querySelector('audio, audio source');
                var audioSrc = audioNode ? String(audioNode.currentSrc || audioNode.src || '') : '';
                var imgEl = document.querySelector('img[src*="captcha" i], img[alt*="captcha" i], [id*="captcha" i] img, [class*="captcha" i] img');
                var imgSrc = imgEl ? String(imgEl.currentSrc || imgEl.src || '').slice(0, 96) : '';
                var sig = [
                    window.location.pathname || '',
                    captchaInp.name || captchaInp.id || '',
                    hasHearText ? 'hear' : 'nohear',
                    audioSrc.slice(0, 96),
                    imgSrc
                ].join('|');

                return JSON.stringify({
                    ready: true,
                    hasHearControl: hasHearText,
                    hasAudioElement: hasAudioEl,
                    expectSixDigits: expectSixDigits,
                    signature: sig
                });
            } catch(e) {
                return JSON.stringify({ ready: false });
            }
        })();
    """.trimIndent()

    fun buildLocateAndClickHearThisCodeJs(): String = """
        (function(){
            try {
                $JS_HELPERS
                function markT(el){
                    if(!el) return '';
                    var existing = el.getAttribute && el.getAttribute('data-pv-human-target');
                    if(existing) return existing;
                    window.__pvTargetSeq = (window.__pvTargetSeq || 0) + 1;
                    var id = 'pv_h_' + window.__pvTargetSeq;
                    try { el.setAttribute('data-pv-human-target', id); } catch(_e){}
                    return id;
                }
                var audioEls = Array.from(document.querySelectorAll('audio, audio source')).filter(function(el){
                    return !!(el.currentSrc || el.src);
                });
                var existingAudioSrc = audioEls.length > 0 ? String(audioEls[0].currentSrc || audioEls[0].src || '') : '';

                var candidates = Array.from(document.querySelectorAll('button, a, [role="button"], [role="link"], span[tabindex], div[tabindex], label, [aria-label*="hear" i], [aria-label*="audio" i], [aria-label*="listen" i], [aria-label*="play" i], [aria-label*="sound" i], [aria-label*="nghe" i]')).filter(function(el){
                    return isVisible(el) && !isDisabledEl(el) && !isBlockedRecoveryNode(el) && !isBackOrDismissControl(el);
                });

                function elemText(el){
                    return ((el.innerText || el.textContent || el.getAttribute('aria-label') || el.getAttribute('title') || el.getAttribute('alt') || el.value || '') + '').replace(/\s+/g, ' ').trim();
                }

                var hearBtn = candidates.find(function(el){
                    var lbl = elemText(el);
                    var aria = (el.getAttribute && (el.getAttribute('aria-label') || el.getAttribute('title') || el.getAttribute('alt') || '')) || '';
                    var cls = (el.className || '') + ' ' + (el.id || '');
                    return /\b(hear this code|hear the code|hear audio|listen to the code|listen to audio|audio challenge|play audio|audio version|nghe mã này|nghe mã|nghe âm thanh|phiên bản âm thanh|đọc mã|audio|speaker|sound|nghe)\b/i.test(lbl + ' ' + aria + ' ' + cls);
                }) || candidates.find(function(el){
                    var lbl = elemText(el).toLowerCase();
                    var attrs = ((el.id||'') + ' ' + (el.className||'') + ' ' + (el.getAttribute('data-testid')||'') + ' ' + (el.getAttribute('href')||'')).toLowerCase();
                    if(/submit|continue|next|tiếp|reload|another text|another image|mã khác/.test(lbl)) return false;
                    return /\b(hear|audio|listen|play|nghe|speaker|sound)\b/.test(lbl) || /audio_challenge|captcha_audio|hear_code|hear-code|audio|speaker|sound/i.test(attrs);
                }) || document.querySelector('button[aria-label*="audio" i], button[aria-label*="sound" i], button[aria-label*="hear" i], a[aria-label*="audio" i], [class*="audio" i] button, [class*="speaker" i] button, [id*="audio" i]') || candidates[0];

                if(!hearBtn){
                    var spans = Array.from(document.querySelectorAll('a, button, span, div')).filter(isVisible);
                    hearBtn = spans.find(function(el){
                        var t = ((el.innerText || el.textContent || '') + '').replace(/\s+/g, ' ').trim();
                        return t.length >= 2 && t.length <= 42 && /^(hear this code|hear audio|listen|play|nghe mã này|nghe mã|play audio|audio|nghe|speaker|sound)$/i.test(t);
                    }) || null;
                }

                if(!hearBtn){
                    return JSON.stringify({
                        found: false,
                        hasAudioElement: existingAudioSrc.length > 0,
                        audioSrc: existingAudioSrc
                    });
                }

                var coords = elementViewportCoords(hearBtn);
                var tid = markT(hearBtn);
                var label = elemText(hearBtn).slice(0, 64);
                return JSON.stringify({
                    found: true,
                    targetId: tid,
                    tapXNorm: coords.xNorm,
                    tapYNorm: coords.yNorm,
                    needsScrollWait: coords.needsScroll,
                    label: label,
                    hasAudioElement: existingAudioSrc.length > 0,
                    audioSrc: existingAudioSrc
                });
            } catch(e) {
                return JSON.stringify({ found: false });
            }
        })();
    """.trimIndent()

    fun buildReadCapturedCaptchaAudioJs(): String = """
        (function(){
            try {
                var list = window.__pvAudioCaptures || [];
                var best = null;
                for(var i = list.length - 1; i >= 0; i--){
                    var item = list[i];
                    if(item && item.b64Data && item.b64Data.length > 64){
                        best = item;
                        break;
                    }
                    if(!best && item && item.url){
                        best = item;
                    }
                }
                if(!best){
                    var audioNodes = Array.from(document.querySelectorAll('audio, audio source, [src*="captcha" i][src*="audio" i], a[href*="audio" i]'));
                    for(var j = 0; j < audioNodes.length; j++){
                        var n = audioNodes[j];
                        var src = n.currentSrc || n.src || n.getAttribute('href') || '';
                        if(src){
                            best = { url: src, mimeType: n.type || '', b64Data: '' };
                            if(window.__pvCaptureAudioUrl && window.__pvAudioFetchingUrl !== src){
                                window.__pvAudioFetchingUrl = src;
                                window.__pvCaptureAudioUrl(src, n.type || '');
                            }
                            break;
                        }
                    }
                }
                if(best && !best.b64Data && best.url && window.__pvCaptureAudioUrl && window.__pvAudioFetchingUrl !== best.url){
                    window.__pvAudioFetchingUrl = best.url;
                    window.__pvCaptureAudioUrl(best.url, best.mimeType || '');
                }
                if(!best){
                    return JSON.stringify({ ready: false, hasData: false, captureCount: list.length });
                }
                return JSON.stringify({
                    ready: true,
                    hasData: !!(best.b64Data && best.b64Data.length > 64),
                    url: String(best.url || ''),
                    mimeType: String(best.mimeType || ''),
                    b64Data: String(best.b64Data || ''),
                    captureCount: list.length
                });
            } catch(e) {
                return JSON.stringify({ ready: false, hasData: false, error: String(e && e.message || e) });
            }
        })();
    """.trimIndent()
}

