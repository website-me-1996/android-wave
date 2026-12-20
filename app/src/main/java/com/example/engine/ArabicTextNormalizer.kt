package com.example.engine

/**
 * Multilingual text normalizer specialized for Modern Standard Arabic,
 * Egyptian Arabic, English, and mixed-language social feed posts.
 */
object ArabicTextNormalizer {

    private val diacriticsRegex = Regex("[\u064B-\u065F\u0670\u06D6-\u06ED]")
    private val tatweelRegex = Regex("\u0640+")
    private val punctuationRegex = Regex("[^\\p{L}\\p{N}\\s]+")
    private val multiSpaceRegex = Regex("\\s+")

    private val arabicStopwords = setOf(
        "في", "من", "علي", "على", "الي", "الى", "عن", "مع", "هذا", "هذه",
        "ذلك", "تلك", "التي", "الذي", "الذين", "هو", "هي", "هم", "هن", "انا",
        "نحن", "انت", "انتم", "كان", "كانت", "يكون", "تكون", "ان", "إن", "أن",
        "لا", "لم", "لن", "ما", "مش", "بس", "يعني", "كده", "كدا", "عشان",
        "علشان", "اللي", "اللى", "ده", "دي", "دول", "فيه", "فيها", "بقي",
        "بقى", "كل", "جدا", "فعلا", "اليوم", "دلوقتي", "الان", "الآن", "او",
        "أو", "و", "ثم", "لكن", "بل", "قد", "لقد", "تم", "بعد", "قبل", "بين",
        "the", "and", "for", "that", "this", "with", "are", "was", "were",
        "will", "from", "have", "has", "about", "into", "your", "just", "very"
    )

    /**
     * Normalizes Arabic orthographic variations, removes tashkeel/tatweel,
     * lowercases Latin letters, and collapses whitespace.
     */
    fun normalize(raw: String): String {
        if (raw.isBlank()) return ""
        var text = raw.lowercase()
        text = diacriticsRegex.replace(text, "")
        text = tatweelRegex.replace(text, "")
        text = buildString(text.length) {
            for (ch in text) {
                when (ch) {
                    'أ', 'إ', 'آ', 'ٱ' -> append('ا')
                    'ة' -> append('ه')
                    'ى' -> append('ي')
                    'ؤ' -> append('و')
                    'ئ' -> append('ي')
                    '٠' -> append('0')
                    '١' -> append('1')
                    '٢' -> append('2')
                    '٣' -> append('3')
                    '٤' -> append('4')
                    '٥' -> append('5')
                    '٦' -> append('6')
                    '٧' -> append('7')
                    '٨' -> append('8')
                    '٩' -> append('9')
                    else -> append(ch)
                }
            }
        }
        text = punctuationRegex.replace(text, " ")
        return multiSpaceRegex.replace(text, " ").trim()
    }

    private val francoTokenMap: Map<String, String> = mapOf(
        "3ayez" to "عاوز",
        "3ayz" to "عاوز",
        "3awez" to "عاوز",
        "3awz" to "عاوز",
        "me7tag" to "محتاج",
        "m7tag" to "محتاج",
        "7ad" to "حد",
        "ya3raf" to "يعرف",
        "ye3raf" to "يعرف",
        "a3raf" to "اعرف",
        "eshtery" to "اشتري",
        "ashtery" to "اشتري",
        "shtery" to "اشتري",
        "gneh" to "جنيه",
        "geneh" to "جنيه",
        "le" to "جنيه",
        "egp" to "جنيه",
        "alf" to "الف",
        "alaf" to "الاف",
        "se3r" to "سعر",
        "as3ar" to "اسعار",
        "ghaly" to "غالي",
        "ghalia" to "غالي",
        "moshkela" to "مشكلة",
        "moshkla" to "مشكلة",
        "barmaga" to "برمجة",
        "kors" to "كورس",
        "course" to "كورس",
        "shoghl" to "شغل",
        "wazeefa" to "وظيفة",
        "matloob" to "مطلوب",
        "matlob" to "مطلوب",
        "lelbe3" to "للبيع",
        "llbe3" to "للبيع",
        "mosta3mal" to "مستعمل",
        "msta3mal" to "مستعمل",
        "batareya" to "بطارية",
        "battaria" to "بطارية",
        "kwayes" to "كويس",
        "kwys" to "كويس",
        "makan" to "مكان",
        "bebe3" to "بيبيع",
        "bybe3" to "بيبيع",
        "alex" to "الاسكندرية",
        "iskandaria" to "الاسكندرية",
        "eskendria" to "الاسكندرية",
        "cairo" to "القاهرة",
        "masr" to "مصر",
        "ma3adi" to "المعادي",
        "maadi" to "المعادي",
        "tagamo3" to "التجمع",
        "october" to "اكتوبر",
        "giza" to "الجيزة",
        "mansoura" to "المنصورة",
        "tanta" to "طنطا",
        "riyadh" to "الرياض",
        "jeddah" to "جدة",
        "dubai" to "دبي",
        "atfal" to "اطفال",
        "mob" to "موبايل",
        "laptop" to "لابتوب"
    )

    /**
     * Normalizes Arabic, Egyptian Arabic, English, and Franco-Arabic social posts
     * for semantic embedding, intent detection, and entity extraction.
     */
    fun normalizeWithFranco(raw: String): String {
        val base = normalize(raw)
        if (base.isEmpty()) return ""
        val mapped = base.split(' ')
            .joinToString(" ") { token -> francoTokenMap[token] ?: token }
        return normalize(mapped)
    }

    /**
     * Tokenizes normalized text, strips light Arabic/Egyptian prefixes, and drops stopwords.
     */
    fun tokenize(raw: String): List<String> {
        val normalized = normalize(raw)
        if (normalized.isEmpty()) return emptyList()
        return normalized.split(' ')
            .asSequence()
            .map { token -> stripLightArabicPrefix(token) }
            .filter { it.length >= 2 && it !in arabicStopwords }
            .toList()
    }

    /**
     * Computes a stable 64-bit FNV-1a content fingerprint over normalized text
     * for fast exact-duplicate detection without storing raw post content.
     */
    fun contentFingerprint(raw: String): Long {
        val normalized = normalize(raw)
        var hash = -3750763034362895579L // FNV offset basis 0xcbf29ce484222325
        val prime = 1099511628211L
        for (ch in normalized) {
            hash = hash xor ch.code.toLong()
            hash *= prime
        }
        return hash
    }

    /**
     * Generates character n-grams for morphological resilience across Arabic/Egyptian inflections.
     */
    fun charNgrams(tokens: List<String>, n: Int = 3): List<String> {
        val result = ArrayList<String>(tokens.size * 3)
        for (token in tokens) {
            if (token.length <= n) {
                result.add(token)
            } else {
                for (i in 0..(token.length - n)) {
                    result.add(token.substring(i, i + n))
                }
            }
        }
        return result
    }

    private fun stripLightArabicPrefix(token: String): String {
        if (token.length <= 3) return token
        // Remove definite article and common Egyptian/MSA proclitics conservatively
        var t = token
        if (t.startsWith("وال") && t.length > 5) t = t.substring(3)
        else if (t.startsWith("بال") && t.length > 5) t = t.substring(3)
        else if (t.startsWith("كال") && t.length > 5) t = t.substring(3)
        else if (t.startsWith("لل") && t.length > 4) t = t.substring(2)
        else if (t.startsWith("ال") && t.length > 4) t = t.substring(2)
        return t
    }

    private fun isArabic(ch: Char): Boolean = ch in '\u0600'..'\u06FF'
}
