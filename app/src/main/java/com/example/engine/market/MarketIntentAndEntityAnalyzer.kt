package com.example.engine.market

import com.example.domain.model.ExplicitAudienceCue
import com.example.domain.model.MarketIntent
import com.example.domain.model.MarketSentiment
import com.example.engine.ArabicTextNormalizer

/**
 * Local specialized analyzers running 100% on-device:
 * - Intent Analyzer (8 market intents)
 * - Entity, Purpose & Budget Extractor
 * - Sentiment & Pain-Point Analyzer
 * - Dual-Scope Location Analyzer (topicLocation vs. sourceLocation)
 * - Explicit Contextual Audience Cue detector (strictly explicit cues only)
 */
object MarketIntentAndEntityAnalyzer {

    data class LocalExtractionResult(
        val intent: MarketIntent,
        val sentiment: MarketSentiment,
        val painPointTag: String?,
        val extractedEntity: String?,
        val extractedPurpose: String?,
        val budgetAmountEgp: Int?,
        val topicLocation: String?,
        val sourceLocation: String?,
        val explicitAudienceCue: ExplicitAudienceCue?,
        val isNegatedIntent: Boolean = false,
        val isAdOrNewsMention: Boolean = false,
        val isSarcastic: Boolean = false
    )

    private data class CityDef(val canonicalArabic: String, val aliases: List<String>)

    private val cityDefinitions = listOf(
        CityDef("الإسكندرية", listOf("الاسكندريه", "اسكندريه", "الاسكندرية", "اسكندرية", "سموحه", "سيدي جابر", "ميامي", "العجمي")),
        CityDef("القاهرة", listOf("القاهره", "قاهره", "القاهرة", "مدينه نصر", "المعادي", "التجمع", "مصر الجديده", "وسط البلد", "شبرا", "الزمالك", "حلوان")),
        CityDef("الجيزة", listOf("الجيزه", "جيزه", "الجيزة", "6 اكتوبر", "اكتوبر", "الشيخ زايد", "زايد", "الدقي", "المهندسين", "الهرم", "فيصل")),
        CityDef("البحيرة والإسكندرية", listOf("البحيره", "دمنهور", "كفر الدوار")),
        CityDef("الدلتا والمنصورة", listOf("المنصوره", "الدقهليه", "طنطا", "الغربيه", "الزقازيق", "الشرقيه", "المنوفيه", "شبين", "دمياط", "كفر الشيخ")),
        CityDef("الصعيد", listOf("اسيوط", "المنيا", "سوهاج", "قنا", "الاقصر", "اسوان", "بني سويف", "الفيوم")),
        CityDef("القناة وسيناء", listOf("الاسماعيليه", "بورسعيد", "السويس", "شرم الشيخ", "الغردقه")),
        CityDef("الرياض", listOf("الرياض")),
        CityDef("جدة", listOf("جده", "جدة")),
        CityDef("دبي والإمارات", listOf("دبي", "ابوظبي", "الشارقه", "الامارات")),
        CityDef("الكويت", listOf("الكويت")),
        CityDef("عمّان والأردن", listOf("عمان", "الاردن"))
    )

    private val negatedPurchaseOrSearchPatterns = listOf(
        "مش محتاج اشتري", "مش عاوز اشتري", "مش عايز اشتري", "مش ناوي اشتري",
        "لا اريد شراء", "لست بحاجه لشراء", "مش بدور علي", "مش محتاج", "مش طالب",
        "مبشتريش", "ما اشتريتش", "مش هشتري", "مش رايح اشتري", "not looking to buy", "dont need to buy"
    )

    private val adOrNewsMentionPatterns = listOf(
        "شوفت اعلان عن", "شفت اعلان عن", "شاهدت اعلان", "قرات اعلان", "اعلان عن",
        "خبر عن", "انتشر خبر", "بيقولوا في اعلان", "تقرير عن", "مقال عن", "saw an ad"
    )

    private val sarcasmPatterns = listOf(
        "يا سلام", "بجد والله", "اضحكني", "كوميديا", "تريقه", "شر البليه",
        "هزار ده", "طبعا رخيص جدا", "ما شاء الله رخيص", "اكيد مجانا"
    )

    private val sellOfferPatterns = listOf(
        "للبيع", "متاح لدينا", "متوفر الان", "متوفر لدينا", "احجز الان", "عروضنا",
        "تخفيض", "خصم خاص", "للتواصل واتساب", "للحجز والاستعلام", "بنقدم خدمه",
        "نقدم خدمات", "متاح للتسليم", "بسعر خاص", "خصم لفتره محدوده", "for sale", "available now"
    )

    private val jobHiringPatterns = listOf(
        "مطلوب مبرمج", "مطلوب مطور", "مطلوب مصمم", "مطلوب للعمل", "مطلوب موظف",
        "فرصه عمل", "وظيفه شاغره", "توظيف", "ابعت ال cv", "ارسل السيره", "hiring",
        "job opening", "مطلوب فني", "مطلوب محاسب", "مطلوب مسوق"
    )

    private val purchaseIntentPatterns = listOf(
        "عاوز اشتري", "عايز اشتري", "محتاج اشتري", "اريد شراء", "نويت اشتري",
        "في حدود", "بميزانيه", "ميزانيتي", "مكان بيبيع", "محل بيبيع", "اجيب منين",
        "اشتري منين", "فين الاقي", "حد يعرف مكان", "looking to buy", "want to buy"
    )

    private val serviceSearchPatterns = listOf(
        "حد يعرف كورس", "محتاج كورس", "دوره تعليم", "مركز تعليم", "اكاديميه",
        "حد يعرف دكتور", "حد يعرف مهندس", "حد يعرف شركه", "ورشه صيانه", "مركز صيانه",
        "فني تكييف", "سباك", "نجار", "مدرس خصوصي", "تعليم البرمجه", "شركه شحن",
        "محامي", "مكتب سياحه", "محتاج حد يعمل", "حد يعرف حد بيعمل", "خدمه تصميم"
    )

    private val productSearchPatterns = listOf(
        "حد يعرف لابتوب", "حد يعرف موبايل", "حد يعرف منتج", "حد جرب", "ترشحولي",
        "ترشيح", "ايه احسن", "افضل نوع", "احسن نوع", "مقارنه بين", "بديل", "عاوز بديل",
        "هل فيه", "محتاج تطبيق", "محتاج برنامج", "محتاج مترجم", "حد يعرف مكان",
        "ازاي اشغل", "جهاز يستحمل", "محتاج جهاز", "recommend", "best laptop", "best phone"
    )

    private val complaintPatterns = listOf(
        "مشكله", "سييه جدا", "سيئه جدا", "سيء جدا", "وحش جدا", "اسوا تجربه",
        "الاسعار بقت مبالغ فيها", "الاسعار غاليه", "غالي جدا", "مبالغ فيها", "غلاء",
        "فوق طاقه", "تعدي قدرات", "معدتش قادر", "مش قادر ادفع",
        "بطاريته سيئه", "بطاريته بتفصل", "بتفصل بسرعه", "بطاريه ضعيفه", "بيسخن", "بيهنج", "بيفصل", "نصب",
        "خدمه العملاء سيئه", "تأخير الشحن", "تاخير الشحن", "مفيش دعم", "باظ", "عطل"
    )

    private val positiveExperiencePatterns = listOf(
        "جربت المنتج", "جربته وعجبني", "تجربه ممتازه", "ممتاز جدا", "انصح به",
        "بصراحه ممتاز", "تحفه", "عجبني جدا", "رائع جدا", "افضل تجربه", "شغل محترم"
    )

    private val entityPatterns: List<Pair<String, List<String>>> = listOf(
        "أدوات ذكاء اصطناعي محلية" to listOf("بديل chatgpt", "بدون نت", "من غير نت", "نموذج ذكاء صناعي للموبايل", "اشغل llm محليا", "بدون api", "offline ai", "onnx"),
        "كورس برمجة للأطفال" to listOf("كورس برمجه للاطفال", "تعليم البرمجه للاطفال", "برمجه للاطفال", "كورس برمجه اطفال"),
        "كورسات برمجة وتقنية" to listOf("كورس برمجه", "تعليم البرمجه", "كورس انجولار", "كورس اندرويد", "كورس ذكاء اصطناعي"),
        "لابتوب مستعمل" to listOf("لابتوب مستعمل", "لاب مستعمل", "لاب استيراد", "لابتوب استيراد", "used laptop"),
        "العمل من المنزل والعمل الحر" to listOf("العمل من المنزل", "شغل من البيت", "فريلانس", "عمل حر", "ريموت", "remote work"),
        "الطاقة الشمسية والبديلة" to listOf("طاقه شمسيه", "طاقه بديله", "انفرتر", "بطاريات طاقه", "انقطاع الكهرباء"),
        "لابتوب" to listOf("لابتوب", "لاب توب", "laptop", "ماك بوك", "macbook", "جهاز يستحمل"),
        "موبايل" to listOf("موبايل", "تليفون", "هاتف", "ايفون", "سامسونج", "شاومي", "iphone", "smartphone"),
        "شقق وعقارات" to listOf("شقه", "شقق", "ايجار", "تمليك", "عقار", "كمبوند", "مكتب اداري", "السكن", "تكاليف السكن"),
        "سيارات مستعملة" to listOf("عربيه مستعمله", "سياره مستعمله", "عربيه", "سياره", "كسر زيرو"),
        "صيانة وإصلاح أجهزة" to listOf("صيانه", "تصليح", "مركز صيانه", "شاشه مكسوره", "بطاريه اصليه")
    )

    private val purposePatterns: List<Pair<String, List<String>>> = listOf(
        "البرمجة" to listOf("للبرمجه", "برمجه", "تطوير", "كود", "شغل الكود", "angular", "android", "programming", "coding"),
        "تعليم الأطفال" to listOf("للاطفال", "لاطفالي", "لابني", "لبنتي", "اطفال", "kids"),
        "الدراسة والجامعة" to listOf("للدراسه", "للجامعه", "للكليه", "طلاب", "مذاكره", "هندسه"),
        "التصميم والمونتاج" to listOf("للتصميم", "جرافيك", "مونتاج", "فوتوشوب", "3d"),
        "العمل عن بُعد" to listOf("للشغل", "من البيت", "عمل حر", "فريلانس", "شغل"),
        "الألعاب" to listOf("للالعاب", "جيمنج", "gaming", "العاب"),
        "الاستخدام بدون إنترنت" to listOf("بدون نت", "من غير نت", "محليا", "بدون api", "offline")
    )

    private val painPointPatterns: List<Pair<String, List<String>>> = listOf(
        "ارتفاع الأسعار" to listOf("الاسعار بقت مبالغ فيها", "مبالغ فيها", "الاسعار غاليه", "غالي جدا", "اسعار نار", "ارتفاع الاسعار", "تضخم", "غلاء", "فوق طاقه", "تكاليف السكن"),
        "ضعف البطارية والأداء" to listOf("بطاريته سيئه", "بطاريته بتفصل", "بتفصل بسرعه", "بطاريه ضعيفه", "بيسخن", "بيهنج", "تقطيع", "بطيء"),
        "نقص البدائل المحلية أو المجانية" to listOf("من غير نت", "بدون نت", "بدون api", "بديل مجاني", "بديل محلي", "مفيش بديل"),
        "قلة الجودة والموثوقية" to listOf("مضروب", "مش اصلي", "جوده سيئه", "نصب", "باظ بسرعه", "ضمان"),
        "بطء الدعم أو الشحن" to listOf("خدمه العملاء سيئه", "تاخير الشحن", "مفيش رد", "مفيش دعم", "دعم فني"),
        "صعوبة إيجاد مكان موثوق" to listOf("مكان موثوق", "مكان مضمون", "حد مضمون", "حد يعرف مكان", "فين الاقي")
    )

    private val thousandBudgetRegex = Regex(
        """(\d+(?:\.\d+)?)\s*(?:الف|الاف|ألف|آلاف|k)(?![\p{L}\p{N}])""",
        RegexOption.IGNORE_CASE
    )
    private val directCurrencyBudgetRegex = Regex(
        """(\d{3,6})\s*(?:جنيه|جنيها|ج|ريال|درهم|egp|sar|aed)(?![\p{L}\p{N}])""",
        RegexOption.IGNORE_CASE
    )
    private val rangeBudgetRegex = Regex(
        """(?:في حدود|بحد اقصي|بميزانيه|ميزانيتي|حوالي)\s*(\d{3,6})(?![\p{L}\p{N}])"""
    )

    fun analyze(
        rawPostText: String,
        ocrText: String = "",
        groupOrSourceName: String? = null
    ): LocalExtractionResult {
        val combinedRaw = buildString {
            append(rawPostText.trim())
            if (ocrText.isNotBlank()) {
                if (isNotEmpty()) append(' ')
                append(ocrText.trim())
            }
        }
        val normalized = ArabicTextNormalizer.normalizeWithFranco(combinedRaw)
        val normalizedSource = ArabicTextNormalizer.normalizeWithFranco(groupOrSourceName.orEmpty())

        val isNegated = containsAny(normalized, negatedPurchaseOrSearchPatterns)
        val isAdOrNews = containsAny(normalized, adOrNewsMentionPatterns)
        val isSarcastic = containsAny(normalized, sarcasmPatterns)

        val budget = extractBudgetEgp(normalized)
        val entity = extractFirstMatch(normalized, entityPatterns)
        val purpose = extractFirstMatch(normalized, purposePatterns)
        val painPoint = extractFirstMatch(normalized, painPointPatterns)
        val intent = detectIntent(
            normalized = normalized,
            hasBudget = budget != null,
            hasPainPoint = painPoint != null,
            isNegated = isNegated,
            isAdOrNews = isAdOrNews,
            isSarcastic = isSarcastic
        )
        val sentiment = detectSentiment(normalized, intent, painPoint != null, isSarcastic)
        val topicLocation = detectLocation(normalized)
        val sourceLocation = detectLocation(normalizedSource)
        val audienceCue = detectExplicitAudienceCue(normalized, normalizedSource)

        return LocalExtractionResult(
            intent = intent,
            sentiment = sentiment,
            painPointTag = painPoint,
            extractedEntity = entity,
            extractedPurpose = purpose,
            budgetAmountEgp = budget,
            topicLocation = topicLocation,
            sourceLocation = sourceLocation,
            explicitAudienceCue = audienceCue,
            isNegatedIntent = isNegated,
            isAdOrNewsMention = isAdOrNews,
            isSarcastic = isSarcastic
        )
    }

    private fun detectIntent(
        normalized: String,
        hasBudget: Boolean,
        hasPainPoint: Boolean,
        isNegated: Boolean,
        isAdOrNews: Boolean,
        isSarcastic: Boolean
    ): MarketIntent {
        // Explicit negation guard: "مش محتاج أشتري لابتوب دلوقتي" MUST NEVER become PURCHASE_INTENT!
        if (isNegated) {
            val complaintScore = countMatches(normalized, complaintPatterns)
            return if (complaintScore >= 2) MarketIntent.COMPLAINT else MarketIntent.DISCUSSION_NEWS
        }

        // Ad / news mention guard: "شوفت إعلان عن لابتوب مستعمل" is informational, NOT demand or supply!
        if (isAdOrNews) {
            return MarketIntent.DISCUSSION_NEWS
        }

        val sellScore = countMatches(normalized, sellOfferPatterns)
        val jobScore = countMatches(normalized, jobHiringPatterns)
        val purchaseScore = countMatches(normalized, purchaseIntentPatterns) + if (hasBudget && sellScore == 0) 2 else 0
        val serviceScore = countMatches(normalized, serviceSearchPatterns)
        val productScore = countMatches(normalized, productSearchPatterns)
        val complaintScore = countMatches(normalized, complaintPatterns) + if (hasPainPoint) 1 else 0
        val positiveScore = if (isSarcastic) 0 else countMatches(normalized, positiveExperiencePatterns)

        // Priority order reflects commercial signal clarity
        if (sellScore >= 1 && purchaseScore == 0 && productScore == 0 && serviceScore == 0) {
            return MarketIntent.SELL_OFFER
        }
        if (jobScore >= 1) {
            return MarketIntent.JOB_HIRING
        }
        if (purchaseScore >= 2 || (purchaseScore >= 1 && hasBudget)) {
            return MarketIntent.PURCHASE_INTENT
        }
        if (serviceScore >= 1 && sellScore == 0) {
            return MarketIntent.SERVICE_SEARCH
        }
        if (productScore >= 1 && sellScore == 0) {
            return MarketIntent.PRODUCT_SEARCH
        }
        if (complaintScore >= 2 || (complaintScore >= 1 && positiveScore == 0 && sellScore == 0)) {
            return MarketIntent.COMPLAINT
        }
        if (positiveScore >= 1) {
            return MarketIntent.POSITIVE_EXPERIENCE
        }
        if (sellScore >= 1) {
            return MarketIntent.SELL_OFFER
        }
        if (purchaseScore >= 1) {
            return MarketIntent.PURCHASE_INTENT
        }
        return MarketIntent.DISCUSSION_NEWS
    }

    private fun detectSentiment(
        normalized: String,
        intent: MarketIntent,
        hasPainPoint: Boolean,
        isSarcastic: Boolean
    ): MarketSentiment {
        if (intent == MarketIntent.COMPLAINT || hasPainPoint || containsAny(normalized, complaintPatterns)) {
            return MarketSentiment.COMPLAINT
        }
        if (!isSarcastic && (intent == MarketIntent.POSITIVE_EXPERIENCE || containsAny(normalized, positiveExperiencePatterns))) {
            return MarketSentiment.POSITIVE
        }
        return MarketSentiment.NEUTRAL
    }

    private fun detectLocation(normalized: String): String? {
        if (normalized.isBlank()) return null
        for (city in cityDefinitions) {
            for (alias in city.aliases) {
                if (containsWholePhrase(normalized, alias)) {
                    return city.canonicalArabic
                }
            }
        }
        return null
    }

    /**
     * Strictly explicit contextual audience cues ONLY — never guesses age from generic topics.
     */
    private fun detectExplicitAudienceCue(normalizedPost: String, normalizedSource: String): ExplicitAudienceCue? {
        val text = "$normalizedPost $normalizedSource"
        return when {
            containsAny(text, listOf("لاطفالي", "للاطفال", "ابني", "بنتي", "اولادي", "اولياء امور", "حضانه", "ابتدائي", "اعدادي")) ->
                ExplicitAudienceCue.PARENTS_KIDS
            containsAny(text, listOf("كليه", "جامعه", "طلاب", "ثانويه عامه", "مشروع تخرج", "دراسات عليا")) ->
                ExplicitAudienceCue.STUDENTS
            containsAny(text, listOf("مطوري", "مبرمج", "مبرمجين", "مطور اندرويد", "angular", "kotlin", "llm", "onnx", "api")) ->
                ExplicitAudienceCue.DEVELOPERS_TECH
            containsAny(text, listOf("بدور علي شغل", "ابحث عن عمل", "حديث التخرج", "سيره ذاتيه", "مقابله عمل")) ->
                ExplicitAudienceCue.JOB_SEEKERS
            containsAny(text, listOf("مشروعي", "صاحب مشروع", "شركه ناشئه", "تجاره الكترونيه", "متجر الكتروني", "عملائي")) ->
                ExplicitAudienceCue.BUSINESS_OWNERS
            else -> null
        }
    }

    private fun extractBudgetEgp(normalized: String): Int? {
        thousandBudgetRegex.find(normalized)?.let { match ->
            val value = match.groupValues[1].toFloatOrNull()
            if (value != null && value in 0.5f..5000f) {
                return (value * 1000f).toInt()
            }
        }
        directCurrencyBudgetRegex.find(normalized)?.let { match ->
            val value = match.groupValues[1].toIntOrNull()
            if (value != null && value in 100..5_000_000) {
                return value
            }
        }
        rangeBudgetRegex.find(normalized)?.let { match ->
            val value = match.groupValues[1].toIntOrNull()
            if (value != null && value in 100..5_000_000) {
                return value
            }
        }
        return null
    }

    private fun extractFirstMatch(normalized: String, definitions: List<Pair<String, List<String>>>): String? {
        for ((label, patterns) in definitions) {
            if (containsAny(normalized, patterns)) return label
        }
        return null
    }

    private fun countMatches(text: String, patterns: List<String>): Int =
        patterns.count { pattern -> containsWholePhrase(text, pattern) }

    private fun containsAny(text: String, patterns: List<String>): Boolean =
        patterns.any { pattern -> containsWholePhrase(text, pattern) }

    private fun containsWholePhrase(text: String, phrase: String): Boolean {
        if (phrase.isBlank() || text.isBlank()) return false
        val idx = text.indexOf(phrase)
        if (idx < 0) return false
        val beforeOk = idx == 0 || text[idx - 1] == ' '
        val endIdx = idx + phrase.length
        val afterOk = endIdx == text.length || text[endIdx] == ' '
        if (beforeOk && afterOk) return true
        // Fallback for light Arabic proclitics (و / ب / ل / ف) attached to the word
        val prefixedOk = idx > 0 && text[idx - 1] in charArrayOf('و', 'ب', 'ل', 'ف') &&
            (idx == 1 || text[idx - 2] == ' ')
        return prefixedOk && afterOk
    }
}
