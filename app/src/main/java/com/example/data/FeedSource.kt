package com.example.data

import com.example.domain.model.FeedPost
import com.example.domain.model.FeedSourceType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Modular interface separating feed content acquisition from semantic analysis and filtering.
 */
interface FeedSource {
    val sourceName: String
    val isDemoMode: Boolean
    val postsFlow: StateFlow<List<FeedPost>>
    fun loadInitialBatch()
    fun loadMore(): Boolean
    fun appendCustomPost(author: String, text: String)
    fun reset()
}

/**
 * Realistic Arabic, Egyptian Arabic, and English demo feed used exclusively inside
 * the clearly labeled "معاينة محلية للتجربة" (Local Demo/Testing Mode) so users can
 * immediately inspect and test WAVE's semantic clustering and collapsing offline.
 */
class DemoArabicFeedSource : FeedSource {

    override val sourceName: String = "معاينة محلية للتجربة"
    override val isDemoMode: Boolean = true

    private val _postsFlow = MutableStateFlow<List<FeedPost>>(emptyList())
    override val postsFlow: StateFlow<List<FeedPost>> = _postsFlow.asStateFlow()

    private var batchCursor = 0
    private var customCounter = 0

    private val initialBatch: List<FeedPost> = listOf(
        FeedPost(
            id = "demo_01",
            author = "كريم منصور",
            sourceLabel = "مجتمع تقني",
            timestampLabel = "منذ 5 دقائق",
            text = "الذكاء الاصطناعي سيستبدل المبرمجين خلال السنوات القادمة وسوق العمل البرمجي يتغير بسرعة غير مسبوقة.",
            sourceType = FeedSourceType.LOCAL_DEMO,
            isSimulatedDemo = true
        ),
        FeedPost(
            id = "demo_02",
            author = "ندى الشريف",
            sourceLabel = "قراءات وكتب",
            timestampLabel = "منذ 8 دقائق",
            text = "انتهيت اليوم من قراءة رواية ثلاثية غرناطة لرضوى عاشور، أسلوب لغوي هادئ يأخذك إلى تفاصيل الأندلس بعمق وإنسانية.",
            sourceType = FeedSourceType.LOCAL_DEMO,
            isSimulatedDemo = true
        ),
        FeedPost(
            id = "demo_03",
            author = "أحمد فوزي",
            sourceLabel = "أخبار التكنولوجيا",
            timestampLabel = "منذ 11 دقيقة",
            text = "انتهى مستقبل مطوري البرمجيات التقليديين؛ الأدوات الذكية أصبحت تكتب الكود أسرع من فرق التطوير الكاملة.",
            sourceType = FeedSourceType.LOCAL_DEMO,
            isSimulatedDemo = true
        ),
        FeedPost(
            id = "demo_04",
            author = "م. سارة عبد الرحمن",
            sourceLabel = "تطوير الواجهات",
            timestampLabel = "منذ 14 دقيقة",
            text = "شرح استخدام الذكاء الاصطناعي في تطوير تطبيقات Angular وبناء مكونات متجاوبة مع خطوات عملية واضحة.",
            sourceType = FeedSourceType.LOCAL_DEMO,
            isSimulatedDemo = true
        ),
        FeedPost(
            id = "demo_05",
            author = "طارق الجندي",
            sourceLabel = "نقاشات البرمجة",
            timestampLabel = "منذ 18 دقيقة",
            text = "بصراحة يا جماعة AI هيقعد المبرمجين في البيت، الشركات بدأت تسريح مهندسين البرمجيات وتعتمد على البرمجة التلقائية.",
            sourceType = FeedSourceType.LOCAL_DEMO,
            isSimulatedDemo = true
        ),
        FeedPost(
            id = "demo_06",
            author = "محمد عبد الله",
            sourceLabel = "مشاركات مهنية",
            timestampLabel = "منذ 21 دقيقة",
            text = "الحمد لله يسعدني مشاركتكم انضمامي رسميًا لفريق هندسة المنتجات كمهندس أول بعد رحلة مليئة بالتعلم والمجهود.",
            sourceType = FeedSourceType.LOCAL_DEMO,
            isSimulatedDemo = true
        ),
        FeedPost(
            id = "demo_07",
            author = "Tech Pulse",
            sourceLabel = "تحليلات رقمية",
            timestampLabel = "منذ 24 دقيقة",
            text = "Software engineers are being replaced by AI agents faster than expected, threatening entry-level coding jobs.",
            sourceType = FeedSourceType.LOCAL_DEMO,
            isSimulatedDemo = true
        ),
        FeedPost(
            id = "demo_08",
            author = "عمر السعيد",
            sourceLabel = "تأملات يومية",
            timestampLabel = "منذ 28 دقيقة",
            text = "الذكاء الاصطناعي يهدد وظائف المبرمجين بشكل مباشر، هل لا يزال تعلم البرمجة خيارًا آمنًا للمستقبل؟",
            sourceType = FeedSourceType.LOCAL_DEMO,
            isSimulatedDemo = true
        ),
        FeedPost(
            id = "demo_09",
            author = "ليلى حسام",
            sourceLabel = "مطبخ وقهوة",
            timestampLabel = "منذ 31 دقيقة",
            text = "جربت تحضير القهوة المختصة بدرجة طحن متوسطة وحرارة 92 مئوية؛ الفارق في توازن النكهة والمرارة مذهل فعلًا.",
            sourceType = FeedSourceType.LOCAL_DEMO,
            isSimulatedDemo = true
        ),
        FeedPost(
            id = "demo_10",
            author = "يوسف حاتم",
            sourceLabel = "مناقشات سوق العمل",
            timestampLabel = "منذ 35 دقيقة",
            text = "انتهى زمن المبرمجين يا شباب، الذكاء الاصطناعي سيستبدل وظائف تطوير البرمجيات بالكامل قريبًا.",
            sourceType = FeedSourceType.LOCAL_DEMO,
            isSimulatedDemo = true
        ),
        FeedPost(
            id = "demo_11",
            author = "د. حسام الدين",
            sourceLabel = "أبحاث تقنية",
            timestampLabel = "منذ 39 دقيقة",
            text = "تقرير بحثي جديد من جامعة ستانفورد حول مستقبل وظائف البرمجة والذكاء الاصطناعي يظهر زيادة الطلب على مهندسي الأنظمة المعمارية بنسبة 28 بالمئة.",
            sourceType = FeedSourceType.LOCAL_DEMO,
            isSimulatedDemo = true
        ),
        FeedPost(
            id = "demo_12",
            author = "مروة طه",
            sourceLabel = "التصوير الفوتوغرافي",
            timestampLabel = "منذ 43 دقيقة",
            text = "التقطت هذه الصور في شارع المعز وقت الفجر قبل الزحام؛ إضاءة الصباح الهادئة تبرز تفاصيل العمارة الإسلامية بجمال نادر.",
            sourceType = FeedSourceType.LOCAL_DEMO,
            isSimulatedDemo = true
        )
    )

    private val extraBatches: List<List<FeedPost>> = listOf(
        listOf(
            FeedPost(
                id = "demo_13",
                author = "شريف عادل",
                sourceLabel = "مشاركات مهنية",
                timestampLabel = "الآن",
                text = "فخور جدًا بحصولي على شهادة إدارة المشاريع الاحترافية وترقيتي لمنصب جديد، شكرًا لكل الفريق على الدعم.",
                sourceType = FeedSourceType.LOCAL_DEMO,
                isSimulatedDemo = true
            ),
            FeedPost(
                id = "demo_14",
                author = "نورهان علي",
                sourceLabel = "مشاركات مهنية",
                timestampLabel = "الآن",
                text = "يسعدني جدًا أن أعلن عن تخرجي بمرتبة الشرف وانضمامي لبرنامج تدريبي جديد في شركة دولية، الحمد لله.",
                sourceType = FeedSourceType.LOCAL_DEMO,
                isSimulatedDemo = true
            ),
            FeedPost(
                id = "demo_15",
                author = "رامي كامل",
                sourceLabel = "مشاركات مهنية",
                timestampLabel = "الآن",
                text = "الحمد لله بعد تعب ومجهود كبير حصلت على جائزة أفضل موظف في الشركة وتمت ترقيتي رسميًا هذا الأسبوع.",
                sourceType = FeedSourceType.LOCAL_DEMO,
                isSimulatedDemo = true
            ),
            FeedPost(
                id = "demo_16",
                author = "سلمى مجدي",
                sourceLabel = "مشاركات مهنية",
                timestampLabel = "الآن",
                text = "فخورة جدًا بانضمامي لفريق التصميم الجديد في الشركة، خطوة مهمة وإنجاز جديد في رحلتي المهنية.",
                sourceType = FeedSourceType.LOCAL_DEMO,
                isSimulatedDemo = true
            ),
            FeedPost(
                id = "demo_17",
                author = "مصطفى زكي",
                sourceLabel = "السفر والطبيعة",
                timestampLabel = "الآن",
                text = "رحلة هادئة إلى واحة سيوة في الشتاء؛ السماء صافية ليلًا والنجوم تظهر بوضوح بعيدًا عن ضوضاء المدن.",
                sourceType = FeedSourceType.LOCAL_DEMO,
                isSimulatedDemo = true
            )
        ),
        listOf(
            FeedPost(
                id = "demo_18",
                author = "صفحة الكوميكس اليومية",
                sourceLabel = "كوميكس وسخرية",
                timestampLabel = "الآن",
                text = "كوميك مضحك: شكلي وأنا بفتح الإيميل يوم الأحد الصبح والمدير باعت عشر مهام قبل القهوة، بوست ساخر للضحك.",
                imagePerceptualHash = 0x55AA55AA55AA55AAL,
                sourceType = FeedSourceType.LOCAL_DEMO,
                isSimulatedDemo = true
            ),
            FeedPost(
                id = "demo_19",
                author = "ميمز آخر الشهر",
                sourceLabel = "كوميكس وسخرية",
                timestampLabel = "الآن",
                text = "ميم ساخر لما المرتب يخلص يوم خمسة في الشهر وتفضل تبص للمحفظة بضحك وهزار.",
                imagePerceptualHash = 0x55AA55AA55AA55ABL, // Near-duplicate perceptual hash (Hamming dist = 1)
                sourceType = FeedSourceType.LOCAL_DEMO,
                isSimulatedDemo = true
            ),
            FeedPost(
                id = "demo_20",
                author = "ضحك يومي",
                sourceLabel = "كوميكس وسخرية",
                timestampLabel = "الآن",
                text = "لما تصحي بدري وتفتكر إن النهاردة إجازة وتطلع وراك امتحانات وكلية، كوميكس وموقف مضحك جدًا.",
                sourceType = FeedSourceType.LOCAL_DEMO,
                isSimulatedDemo = true
            ),
            FeedPost(
                id = "demo_21",
                author = "نكت وميمز",
                sourceLabel = "كوميكس وسخرية",
                timestampLabel = "الآن",
                text = "كوميكس سخرية عن شغل يوم الأحد والمدير والمرتب اللي خلص قبل نص الشهر.",
                sourceType = FeedSourceType.LOCAL_DEMO,
                isSimulatedDemo = true
            ),
            FeedPost(
                id = "demo_22",
                author = "هدى إبراهيم",
                sourceLabel = "تطوير الذات",
                timestampLabel = "الآن",
                text = "تنظيم ملاحظات القراءة في دفتر ورقي بسيط ساعدني كثيرًا على تذكر الأفكار الأساسية بهدوء دون تشتت.",
                sourceType = FeedSourceType.LOCAL_DEMO,
                isSimulatedDemo = true
            )
        )
    )

    override fun loadInitialBatch() {
        if (_postsFlow.value.isEmpty()) {
            _postsFlow.value = initialBatch
            batchCursor = 0
        }
    }

    override fun loadMore(): Boolean {
        if (batchCursor >= extraBatches.size) return false
        _postsFlow.value = _postsFlow.value + extraBatches[batchCursor]
        batchCursor++
        return true
    }

    override fun appendCustomPost(author: String, text: String) {
        if (text.isBlank()) return
        customCounter++
        val customPost = FeedPost(
            id = "custom_test_$customCounter",
            author = author.ifBlank { "منشور تجريبي مضاف" },
            sourceLabel = "اختبار محلي مباشر",
            timestampLabel = "الآن",
            text = text.trim(),
            sourceType = FeedSourceType.LOCAL_DEMO,
            isSimulatedDemo = true
        )
        _postsFlow.value = listOf(customPost) + _postsFlow.value
    }

    override fun reset() {
        batchCursor = 0
        _postsFlow.value = initialBatch
    }
}
