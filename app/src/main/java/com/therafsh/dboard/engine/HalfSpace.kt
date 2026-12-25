package com.therafsh.dboard.engine

/**
 * Where Persian words take a half-space (U+200C): "میخواهم" and "می خواهم" → "می‌خواهم", "کتاب ها" → "کتاب‌ها",
 * "بزرگتر" → "بزرگ‌تر", "خونه ی" → "خونه‌ی". Rules over closed lists of verb stems, endings and adjectives, plus the word
 * list as evidence. A word the rules are not sure of stays as it was typed.
 *
 * @param freq how common a word is (spelled without half-spaces, as Lexicon.freqOf), null for one that is not listed
 */
class HalfSpace(private val freq: (String) -> Float?) {

    private fun listed(w: String) = freq(w) != null

    /** [word] with its half-space; the same string when it takes none, already has one, or is not certain. */
    fun word(word: String): String {
        if (word.length < 4 || word.indexOf(ZWNJ) >= 0 || word in WHOLE) return word
        val p = if (word.startsWith("نمی")) 3 else if (word.startsWith("می")) 2 else 0
        if (p > 0 && isVerb(word.substring(p))) return word.substring(0, p) + ZWNJ + word.substring(p)
        for (s in PLURAL) if (word.endsWith(s)) {
            val stem = word.substring(0, word.length - s.length)
            return if (isPluralStem(stem)) stem + ZWNJ + s else word
        }
        for (s in COMPARATIVE) if (word.endsWith(s)) {
            val stem = word.substring(0, word.length - s.length)
            if (stem in ADJECTIVES && joins(stem.last())) return stem + ZWNJ + s
        }
        return word
    }

    private fun isPluralStem(stem: String): Boolean {
        if (stem.length < 2 || !joins(stem.last()) || stem in NOT_PLURAL || stem in FUNCTION || stem.length == 2 && stem !in SHORT) return false
        // "بچها": the ه of the word itself is missing, and that is a spelling mistake, not a missing half-space
        if (listed(stem + "ه") && (freq(stem + "ه")!! > (freq(stem) ?: 0f))) return false
        return (freq(stem) ?: return false) >= KNOWN
    }

    /**
     * What "[prev] [word]" becomes when [word] is an ending (or [prev] is می / نمی) that belongs to its neighbour: one word, with
     * a half-space where the letters would otherwise run together ("کارها", but "کتاب‌ها"). Null when they are two words.
     */
    fun join(prev: String, word: String): String? {
        val bare = prev.replace(ZWNJ.toString(), "")
        if (bare.length < 2 || word.isEmpty() || word.indexOf(ZWNJ) >= 0 && bare != "می" && bare != "نمی") return null
        if (bare == "می" || bare == "نمی") {
            val rest = word.replace(ZWNJ.toString(), "")
            return if (isVerb(rest) || isAaVerb(rest)) bare + ZWNJ + word else null
        }
        val ok = when {
            bare in FUNCTION -> false
            word in PLURAL -> takesPlural(bare, word)
            word == "ترین" -> bare in ADJECTIVES || listed(bare + word) || (bare.length >= 3 && listed(bare) && !verbal(bare))
            word == "تر" || word == "تری" -> bare in ADJECTIVES || listed(bare + word) && bare.length >= 3
            word in AFTER_YEH && bare.last() == 'ی' -> !verbal(bare)
            word in AFTER_HE -> endsInSilentHe(bare)
            else -> false
        }
        if (!ok) return null
        return if (joins(bare.last())) prev + ZWNJ + word else prev + word
    }

    private fun takesPlural(bare: String, word: String): Boolean {
        if (listed(bare + "ها") || listed(bare + "های")) return true
        // "های" and the longer ones are never words of their own; "ها" is also a particle: "دیر نکنی ها", "خوبه ها"
        if (word != "ها") return !verbal(bare)
        if (bare.length < 3 || verbal(bare)) return false
        val f = freq(bare) ?: return false
        // "درسته" is "درست" + "is", the commoner word of the two; "دروازه" is a word of its own
        return bare.last() != 'ه' || bare in HE_NOUNS || f > (freq(bare.dropLast(1)) ?: 0f)
    }

    /** a form of a verb, with or without its prefix: an ending after it is a word of its own */
    private fun verbal(w: String): Boolean {
        if (w in VERBAL) return true
        for (p in arrayOf("نمی", "می", "ن", "ب", "")) if (w.length > p.length + 1 && w.startsWith(p)) {
            val r = w.substring(p.length)
            // without a prefix "بازی", "خوابم" or "سوزن" look like verbs too: only the past is taken for one there
            if (if (p == "" || p == "ن" || p == "ب") pastForm(r) || p != "" && presentForm(r) && !listedNoun(w) else isVerb(r)) return true
        }
        return false
    }

    private fun listedNoun(w: String) = listed(w + "های") || listed(w + "ها")

    /** ه that is not spoken ("خونه", "رفته"), not the consonant of "راه", "کوه", "ده" */
    private fun endsInSilentHe(w: String): Boolean {
        if (w.length < 3 || w.last() != 'ه' || w in SPOKEN_HE) return false
        val c = w[w.length - 2]
        return c != 'ا' && c != 'و' || w in SILENT_HE
    }

    /** what may follow می: a stem with a person ending, a past stem on its own, and an object ending after them ("میبینمش") */
    fun isVerb(rest: String): Boolean {
        if (rest in IMPERSONAL) return true
        if (presentForm(rest) || pastForm(rest)) return true
        for (o in OBJECTS) if (rest.length > o.length + 2 && rest.endsWith(o)) {
            val r = rest.substring(0, rest.length - o.length)
            if (presentForm(r) || pastForm(r)) return true
        }
        return false
    }

    /** after a separate می also the forms that are written together otherwise ("میاد") */
    private fun isAaVerb(rest: String): Boolean {
        for (e in PRESENT) if (rest.endsWith(e) && rest.substring(0, rest.length - e.length) in AA_STEMS) return true
        for (e in PAST) if (rest.endsWith(e) && rest.substring(0, rest.length - e.length) in AA_PAST) return true
        return false
    }

    private fun presentForm(r: String): Boolean {
        for (e in PRESENT) if (r.length > e.length && r.endsWith(e)) {
            val stem = r.substring(0, r.length - e.length)
            if (stem.length == 1) { if (e in (ONE_LETTER[stem] ?: continue)) return true } else if (stem in PRESENT_STEMS) return true
        }
        return false
    }

    private fun pastForm(r: String): Boolean {
        for (e in PAST) if (r.length > e.length && r.endsWith(e) && r.substring(0, r.length - e.length) in PAST_STEMS) return true
        return false
    }

    companion object {
        private const val ZWNJ = '\u200c'
        /** ln count + 8.5, see Lexicon: seen about 60 times */
        private const val KNOWN = 12.6f

        /** letters that run into the next one; after the others a half-space changes nothing */
        fun joins(c: Char) = c !in "اآأإدذرزژوؤء"

        private fun set(s: String) = s.trim().split(Regex("\\s+")).toHashSet()

        private val PLURAL = arrayOf(
            "هایشان", "هایتان", "هایمان", "هاشون", "هاتون", "هامون", "هایش", "هایت", "هایم", "هایی", "هاست", "های", "هاش", "هات", "هام", "ها",
        )
        private val COMPARATIVE = arrayOf("ترین", "تره", "ترم", "تری", "ترن", "ترها", "تر")
        private val AFTER_YEH = set("ایم اید اند")
        private val AFTER_HE = set("ی ای ام ایم اید اند ات اش ایی")

        // ---- verbs ------------------------------------------------------------------------------------------------------
        private val PRESENT = arrayOf("ند", "ید", "ین", "یم", "ن", "م", "ی", "د", "ه")
        private val PAST = arrayOf("ند", "ید", "ین", "یم", "ن", "م", "ی", "ه", "")
        private val OBJECTS = arrayOf("شون", "تون", "مون", "شان", "تان", "مان", "ش", "ت", "م")
        private val IMPERSONAL = set("توان بایست بایستی")

        /** the spoken stems of one letter (گفتن, رفتن, شدن, دادن) with the endings they take */
        private val ONE_LETTER = mapOf(
            "گ" to set("م ی ه یم ین ید ن ند"), "ر" to set("م ی ه یم ین ید ن ند"),
            "ش" to set("م ی ه یم ین ید ن ند"), "د" to set("م ی ه یم ین ید ن ند"),
        )
        private val PRESENT_STEMS = set(
            """
            کن شو گو گوی رو ده دان دون خواه خوا توان تون بین گیر زن خور بر آور یاب ساز سوز شناس فهم کش کشون کشان نویس خون خوان
            خواب پرس ترس ترسون ترسان رس رسون رسان گذر گذرون گذران گذار ذار زار گرد گردون گردان چرخ چرخون چرخان مون مان شین شنو شکن
            شکون بند خند خندون خندان خر فروش پوش پوشون دو دوز دزد دار باش بخش جنگ پر پرون لرز لرزون رقص رقصون ریز سپار سپر شمار
            شمر شور شوی مال چسب چسبون چسبان چین پیچ پیچون پز پذیر پسند پرست پرور پاش پلک پوس پیما تاب تاز تپ تراش ترک ترکون جه جو
            جوی جنب خار خراش خشکون خیز رنجون رون ران روب سنج سوزون سوزان سرا سرای شکاف طلب غلت غلتون فرست فشار فریب کار کوب کوش
            گزین گنج لنگ لیس میر نال نگر نواز نوش نما نمای بلع بوس بوی بار باز چلون چک شاش فهمون فهمان ارز افت انداز ایست افزا
            افزای آموز آزما آمیز آویز آشام آرا آرای آسای خیسون جنبون
            """,
        )
        private val PAST_STEMS = set(
            """
            کرد شد گفت رفت داد دونست دانست خواست تونست توانست دید گرفت زد خورد برد یافت ساخت سوخت شناخت فهمید کشید کشت نوشت خوند
            خواند خوابید پرسید ترسید رسید رسوند رساند گذشت گذاشت ذاشت زاشت گشت چرخید چرخوند موند ماند نشست شست شنید شکست شکوند بست
            خندید خرید فروخت پوشید دوید دوخت دزدید داشت بود بخشید جنگید پرید پروند لرزید رقصید ریخت سپرد شمرد مالید چسبید چید
            پیچید پخت پذیرفت پسندید پاشید تابید تپید تراشید ترکید ترکوند جوشید جست خارید خشکید خیزید رنجید رنجوند روند راند سنجید
            طلبید فرستاد فشرد کاشت کاست کوبید کوشید گزید گنجید لنگید لیسید مرد نالید نواخت نوشید نمود وزید بلعید بوسید بویید باخت
            بارید قاپید چکید گردوند گردید گذروند گذراند کشوند خندوند ترسوند سوزوند فهموند پیمود زیست افتاد انداخت ایستاد آموخت
            ارزید
            """,
        )
        /** آمدن / آوردن are written together in chat ("میاد", "میارم"); only a می that was typed apart is joined to them */
        private val AA_STEMS = set("آ آی آر ا ای ار یا یار فت وفت ندا نداز فتاد")
        private val AA_PAST = set("آمد آورد اومد آوردن اورد امد ومد ورد فتاد وفتاد نداخت")

        /** words that begin like a verb form and are more often something else */
        private val WHOLE = set(
            """
            میدان میدون میان میون میانه میانی میزان میزون میمون میمونی میمونا میلاد میراث میخانه میهمان نمیر میهن میوه میزم میزت
            میزش میزمون میزتون میزشون میشا مینا میترا میرا میرزا میران میکده تنها تنهای تنهایی تنهام تنهات تنهاش تنهاست تنهامون
            تنهاتون تنهاشون منتها انتها انتهای آنها آنهایی آنهاست انها انهایی اونها اونهایی اونهاست اینها اینهایی اینهاست بها بهای
            بهایی بهاش بهات بهام
            """,
        )

        // ---- nouns ------------------------------------------------------------------------------------------------------
        /** the nouns of two letters */
        private val SHORT = set("زن سگ شب لب گل رگ دل پل آب قد سن سد خط تب بت غم بم جن فن شن مخ دم فک کت")
        private val NOT_PLURAL = set(
            """
            مان تان شان مون تون شون هات هاش ایت ازاین ازاون ازون واین التحصیل 
            تن منت انت ب من بین درن بتن شانگ دن آرک ال ات سو اب مت مب اش نن کی گر رس هم بچ کوچ آن این اون ان نی به چی که بینن بی
            تو گرانب کل
            """,
        )
        private val HE_NOUNS = set(
            """
            خونه خانه بچه نامه برنامه مدرسه جمله کلمه خاطره پنجره شماره نقشه نتیجه قصه گربه پرنده راننده نویسنده خواننده بیننده
            شنونده هفته ثانیه دقیقه لحظه مغازه رشته نقطه نمونه گزینه پروژه مقاله مجله روزنامه شبکه قطعه وسیله هزینه جلسه مرحله
            مسئله مساله رابطه تجربه علاقه وظیفه جامعه نسخه صفحه پوشه برگه حرفه پله پایه دسته کیسه بسته گله ستاره سیاره اداره محله
            منطقه ریشه شاخه غنچه میوه دنده لوله پارچه جوجه خاله عمه نوه همسایه بیچاره دیوونه دیوانه فرشته رسانه سامانه یارانه
            اطلاعیه لایه سایه نظریه ماهواره مجموعه پرونده شرکت‌کننده کننده فروشنده استفاده‌کننده مصاحبه معامله حمله حادثه جزیره
            قبیله قافیه تخته شیشه آینه آیینه ملافه پرده سفره کوچه باغچه حوله جعبه جزوه دفترچه خواسته گذشته نوشته دکمه
            """,
        )
        /** ه after ا or و that is silent, and ه that is spoken after another letter */
        private val SILENT_HE = set("میوه نوه قهوه جلوه شیوه گیوه بیوه جزوه عشوه رشوه")
        private val SPOKEN_HE = set(
            """
            
            که به چه نه سه ده مه ته زه له یه بله آره باشه اگه دیگه  مگه بده توجه متوجه فقیه تنبیه تشبیه شبیه فرمانده موجه وجه
            فربه مرفه سفیه گره زره نگه شه گنه مشابه چته چشه چمه
            """,
        )

        // ---- the rest ---------------------------------------------------------------------------------------------------
        /** words nothing is ever hung on */
        private val FUNCTION = set(
            """
            خود بهش بهم بهت ازش ازم ازت بهشون بهتون بهمون همونا اینا اونا  
            که به از با در تا رو را و یا اگر اگه مگه چون چه چی نه آره بله خب هم همین همون پس اما ولی برای بی هر هیچ یه یک دو سه
            چهار پنج شش هفت هشت ده باشه دیگه الان بعد فقط باید شاید چرا کجا کی حتی مثل بدون نباید لطفا مرسی ممنون سلام می نمی های
            ها
            """,
        )
        /** forms the stems above do not show */
        private val VERBAL = set(
            """
            است هست نیست هستم هستی هستیم هستید هستین هستن هستند نیستم نیستی نیستیم نیستید نیستین نیستن نیستند باش نباش باشه نباشه باشم باشی
            باشیم باشید باشین باشن باشند کن بکن نکن بیا نیا برو نرو بگو نگو بده نده بخور نخور بزن نزن ببین نبین بگیر نگیر بذار نذار میاد میام میای
            میایم میاین میان نمیاد نمیام نمیای بیاد بیام بیای بیایم بیاین بیان نیاد نیام نیای نیاین نیان دارم داری داره داریم دارید دارین دارن دارند
            ندارم نداری نداره نداریم ندارید ندارین ندارن خواهم خواهی خواهد کنم کنی کنه کنیم کنید کنین کنن شم شی شه شیم شین شن بشه نشه
            """,
        )
        private val ADJECTIVES = set(
            """
            سیاه سفید قرمز گنده شبیه عظیم ثروتمند قدرتمند زیبا بد زشت زود دیر دور کوتاه ارزشمند هوشمند 
            بزرگ کوچک کوچیک سریع نزدیک قوی مهم آروم آرام آسون آسان راحت پایین باهوش گرم سخت خطرناک قشنگ دقیق خوشگل یواش ارزون
            ارزان جوون جوان جالب خوشحال باحال عمیق محکم معروف سنگین سبک طولانی قدیمی جدی عجیب غمگین غریب شیرین تلخ خوشمزه تمیز
            کثیف شلوغ خلوت باریک نازک ضخیم کلفت پهن بلند ساکت تاریک روشن خنک خشک نرم سفت مشکل واضح کامل ناقص عالی قبل جلو صمیمی
            مهربون مهربان عصبی خسته زرنگ تنبل احمق خشن وحشی ظریف شیک لوکس غنی فقیر پولدار خوشبخت بدبخت سالم مریض ضعیف چاق لاغر پیر
            خوش خوب گرون گران وسیع تنگ گشاد خفن داغ خالص غلیظ رقیق مفید مناسب منطقی علمی عملی اصلی جزئی کلی رسمی شخصی عمومی مخفی
            واقعی طبیعی معمولی ابتدایی پیچیده ساده آماده تازه زنده کهنه شایسته برجسته پیشرفته گسترده فشرده صادق مطمئن موفق خلاق
            فعال حساس حیاتی قطعی احتمالی اقتصادی امن شدید خفیف لطیف کثیر قلیل متفاوت متنوع مدرن پررنگ کمرنگ جذاب محبوب موثق شریف
            نجیب وفادار مستقل مسئول وحشتناک ترسناک دردناک خجالتی منظم مرتب شفاف صاف کج نحیف عاقل دانا نادان مجهز مسلح
            """,
        )
    }
}
