package com.cinematv.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Interface language. Every visible phrase goes through t(); when Arabic is on, it is looked up
 * here (anything missing simply stays in English). Titles and descriptions come from Cinemana and
 * follow the "Titles" setting instead.
 */
object Strings {
    var arabic by mutableStateOf(false)

    val ar: Map<String, String> = mapOf(
        // navigation
        "Search" to "بحث", "Home" to "الرئيسية", "Movies" to "أفلام", "Series" to "مسلسلات",
        "My List" to "قائمتي", "Favourites" to "المفضلة", "History" to "سجل المشاهدة", "Settings" to "الإعدادات",
        // home
        "Play" to "تشغيل", "Resume" to "استئناف", "More info" to "المزيد",
        "Featured" to "مميز", "Continue watching" to "متابعة المشاهدة", "Recently watched" to "شوهد مؤخراً",
        "Collections" to "المجموعات",
        "Login failed" to "فشل تسجيل الدخول",
        "Couldn't load Cinemana. Check your connection (the service is only reachable from some networks)." to
            "تعذّر تحميل سينمانا. تحقّق من الاتصال (الخدمة متاحة من بعض الشبكات فقط).",
        "Wrong email/username or password." to "البريد/اسم المستخدم أو كلمة المرور غير صحيحة.",
        "An account made with Google has no password yet: set one with “Forgot password” on account.shabakaty.cc." to
            "الحساب الذي أُنشئ عبر Google ليست له كلمة مرور بعد: أنشئ واحدة عبر «نسيت كلمة المرور» في account.shabakaty.cc.",
        "Enter your Shabakaty username and password" to "أدخل اسم المستخدم وكلمة المرور لحساب شبكتي",
        "Subscribe" to "اشتراك", "Subscribed" to "مشترك", "Subscribed to new episodes" to "تم الاشتراك بالحلقات الجديدة",
        "Subscription cancelled" to "تم إلغاء الاشتراك", "Couldn't change the subscription. Try again." to "تعذّر تغيير الاشتراك. حاول مجدداً.",
        // v1.22: Settings → Subscriptions
        "Subscriptions" to "الاشتراكات", "OK: on / off" to "OK: تشغيل / إيقاف", "OK: try again" to "OK: حاول مجدداً",
        "None yet. To subscribe to a series, open it and choose Subscribe." to "لا توجد اشتراكات بعد. للاشتراك بمسلسل افتح صفحته واختر اشتراك.",
        "Couldn't load your subscriptions" to "تعذّر تحميل اشتراكاتك",
        "Sign in to subscribe to series and manage them here." to "سجّل الدخول للاشتراك بالمسلسلات وإدارتها من هنا.",
        "Next episode" to "الحلقة التالية", "NEW SEASON" to "موسم جديد", "NEW EPISODE" to "حلقة جديدة",
        "Playing now" to "يُعرض الآن",
        "Reset to default" to "استعادة الإعدادات الافتراضية", "Subtitles are off" to "الترجمة متوقفة",
        "Preview at TV proportions" to "معاينة بنسب شاشة التلفاز",
        "m left" to " د متبقية",
        "Exit Cinemana?" to "الخروج من سينمانا؟", "Stay" to "البقاء", "Exit" to "خروج",
        // details
        "aired on TV" to "عُرضت على التلفاز", "airs on TV" to "تُعرض على التلفاز", "not on Cinemana yet" to "لم تُضف إلى سينمانا بعد",
        "and" to "و", "more" to "أخرى", "today" to "اليوم", "tomorrow" to "غداً", "yesterday" to "أمس",
        "Start over" to "من البداية", "In My List" to "في قائمتي", "Favourite" to "مفضل", "In Favourites" to "في المفضلة",
        "Season" to "الموسم", "Specials" to "حلقات خاصة", "Episodes" to "الحلقات",
        "season" to "موسم", "seasons" to "مواسم", "Starring" to "بطولة", "Watched" to "تمت المشاهدة",
        "WATCHED" to "تمت المشاهدة", "UP NEXT" to "التالي", "m" to " د", "h" to " س", "Cast & crew" to "طاقم العمل",
        "More like this" to "أعمال مشابهة", "Actor" to "ممثل", "Director" to "مخرج", "Writer" to "كاتب",
        "titles" to "عمل", "Movie" to "فيلم",
        // lists & search
        "All" to "الكل", "Nothing here yet" to "لا يوجد شيء هنا بعد", "No titles in this genre yet" to "لا توجد أعمال في هذا التصنيف بعد",
        "Nothing watched yet" to "لم تشاهد شيئاً بعد",
        "Showing what was watched on this TV. Sign in to include the website and phone app." to
            "يظهر ما شوهد على هذا التلفاز. سجّل الدخول لإضافة الموقع وتطبيق الهاتف.",
        "Type a title to search Cinemana" to "اكتب اسم عمل للبحث في سينمانا",
        "Sign in" to "تسجيل الدخول", "Sign out" to "تسجيل الخروج", "Try again" to "حاول مجدداً",
        "Recently added" to "أضيف مؤخراً", "Newest" to "الأحدث", "Oldest" to "الأقدم", "Top rated" to "الأعلى تقييماً",
        "Most viewed" to "الأكثر مشاهدة", "A–Z" to "أ–ي", "My List is empty" to "قائمتك فارغة",
        "No favourites yet" to "المفضلة فارغة", "Sign in to see" to "سجّل الدخول لعرض",
        // settings
        "Account" to "الحساب", "Signed in as" to "مسجّل باسم", "Not signed in" to "غير مسجّل الدخول",
        // v1.64: each account's own things
        "Earlier viewing on this TV" to "مشاهدات سابقة على هذا التلفاز",
        "titles watched here before each account kept its own" to "عناوين شوهدت هنا قبل أن يحتفظ كل حساب بسجله الخاص",
        "OK: add them to this account" to "OK: أضفها إلى هذا الحساب",
        "Added to this account" to "أُضيفت إلى هذا الحساب",
        "Your Shabakaty sign-in has ended. Sign in again to see your Continue watching and lists." to
            "انتهى تسجيل دخولك إلى شبكتي. سجّل الدخول مجدداً لترى متابعة المشاهدة وقوائمك.",
        "The TV couldn't save what you watched: its storage may be full." to
            "تعذّر على التلفاز حفظ ما شاهدته: قد تكون مساحة التخزين ممتلئة.",
        "Content filter" to "تصفية المحتوى", "Default" to "افتراضي", "Family" to "العائلة", "Kids" to "الأطفال",
        "Home rows language" to "لغة صفوف الرئيسية", "Titles" to "العناوين", "English titles" to "عناوين إنجليزية",
        "Arabic titles" to "عناوين عربية", "Subtitles" to "الترجمة", "On by default" to "مفعّلة افتراضياً",
        "Autoplay next episode" to "تشغيل الحلقة التالية تلقائياً",
        "Off" to "إيقاف",
        "App language" to "لغة التطبيق", "Home rows" to "صفوف الرئيسية",
        "Move up" to "للأعلى", "Move down" to "للأسفل", "Reset" to "إعادة ضبط",
        "Version" to "الإصدار", "Check for updates" to "البحث عن تحديثات",
        "Test builds" to "نسخ التجربة", "Updates also offer versions still being tested" to "تعرض التحديثات أيضاً النسخ التي ما زالت قيد التجربة",
        "Test build available" to "نسخة تجربة متاحة", "not a release" to "ليست إصداراً",
        "Checking…" to "جارٍ البحث…", "You have the latest version" to "لديك أحدث إصدار",
        // updates
        "Update available" to "يتوفر تحديث",
        "Install" to "تثبيت", "Later" to "لاحقاً", "Downloading…" to "جارٍ التنزيل…", "Download failed" to "فشل التنزيل",
        "Open setting" to "فتح الإعداد",
        "First allow Cinemana TV to install updates: on the next screen turn it on, press Back, then choose Install again." to
            "اسمح أولاً لسينمانا TV بتثبيت التحديثات: فعّل الخيار في الشاشة التالية، اضغط رجوع، ثم اختر تثبيت مجدداً.",
        // player
        "Skip intro" to "تخطي المقدمة", "Up next" to "التالي", "Next episode in" to "الحلقة التالية خلال",
        "Play next episode" to "تشغيل الحلقة التالية", "Subtitle style" to "شكل الترجمة",
        "Mark" to "تحديد", "as watched" to "كمُشاهَد", "as not watched" to "كغير مُشاهَد",
        "the whole series" to "المسلسل كاملاً", "all episodes" to "كل الحلقات",
        "episodes marked as watched" to "حلقة حُددت كمُشاهَدة", "episodes marked as not watched" to "حلقة حُددت كغير مُشاهَدة",
        "DUBBED" to "مدبلج", "Arabic" to "عربي", "Arabic (dubbed and Arabic titles)" to "عربي (مدبلج وأعمال عربية)",
        "Sleep timer" to "مؤقت النوم", "The sound fades out, then the video pauses" to "يخفت الصوت تدريجياً ثم يتوقف الفيديو مؤقتاً",
        "At the end of this episode" to "عند نهاية هذه الحلقة", "At the end of this title" to "عند نهاية هذا العمل",
        "End of this episode" to "نهاية هذه الحلقة", "End of this title" to "نهاية هذا العمل", "minutes" to "دقيقة",
        "min left" to "د متبقية", "Slow connection: switched to" to "الاتصال بطيء: تم التبديل إلى",
        "Connection recovered: back to" to "تحسّن الاتصال: عودة إلى",
        "Timing" to "التوقيت", "As in the file" to "كما في الملف", "s later" to "ث لاحقاً", "s earlier" to "ث مبكراً",
        "This subtitle's timing can't be changed" to "لا يمكن تغيير توقيت هذه الترجمة",
        "Quality" to "الجودة", "Playback" to "التشغيل", "Speed" to "السرعة", "Audio" to "الصوت", "Normal" to "عادية",
        "Resume from" to "استئناف من", "Start from the beginning" to "البدء من البداية",
        "Are you still watching?" to "هل ما زلت تشاهد؟", "Stop" to "إيقاف",
        "Pause" to "إيقاف مؤقت", "Back 10s" to "رجوع 10ث", "Forward 10s" to "تقديم 10ث", "More" to "المزيد", "Ends at" to "ينتهي الساعة",
        "Retry" to "إعادة المحاولة", "Back" to "رجوع", "Text size" to "حجم النص", "Background" to "الخلفية",
        "Line spacing" to "تباعد الأسطر", "Position" to "الموضع", "Colour" to "اللون", "Font" to "الخط", "New" to "الجديد", "Classic" to "الكلاسيكي",
        "TV default" to "خط التلفاز", "Lateef" to "لطيف", "Alyamama" to "اليمامة",
        "Edge" to "الحواف", "Soft shadow" to "ظل ناعم", "Outline and shadow" to "إطار وظل", "Outline" to "إطار",
        "Sharp shadow" to "ظل حاد", "None" to "بلا", "White" to "أبيض",
        "Yellow" to "أصفر", "Cyan" to "سماوي",
        // v15
        "Loading…" to "جارٍ التحميل…", "Because you watched" to "لأنك شاهدت",
        "Language & content" to "اللغة والمحتوى", "About & updates" to "حول التطبيق والتحديثات",
        "Sign in to sync My List, Favourites and History with the website and phone app." to
            "سجّل الدخول لمزامنة قائمتي والمفضلة وسجل المشاهدة مع الموقع وتطبيق الهاتف.",
        "Starts the next episode when one ends" to "يبدأ الحلقة التالية عند انتهاء الحالية",
        "This is how subtitles will look" to "هكذا ستظهر الترجمة",
        "OK: show / hide" to "OK: إظهار / إخفاء", "move" to "نقل", "MOVING" to "نقل",
        "Show every row in Cinemana's order" to "إظهار كل الصفوف بترتيب سينمانا", "NEW" to "جديد",
        // v1.4
        "Couldn't play this video" to "تعذّر تشغيل هذا الفيديو", "◀ ▶ to change" to "◀ ▶ للتغيير",
        "Go to show" to "الذهاب إلى المسلسل", "Add to My List" to "إضافة إلى قائمتي", "Remove from My List" to "إزالة من قائمتي",
        "Added to My List" to "أضيف إلى قائمتي", "Removed from My List" to "أزيل من قائمتي",
        "Add to Favourites" to "إضافة إلى المفضلة", "Remove from Favourites" to "إزالة من المفضلة",
        "Added to Favourites" to "أضيف إلى المفضلة", "Removed from Favourites" to "أزيل من المفضلة",
        "Remove from Continue watching" to "إزالة من متابعة المشاهدة", "Removed from Continue watching" to "أزيل من متابعة المشاهدة",
        "Remove from Recently watched" to "إزالة من شوهد مؤخراً", "Removed from Recently watched" to "أزيل من شوهد مؤخراً",
        "Couldn't update, try again" to "تعذّر التحديث، حاول مجدداً", "Genre" to "التصنيف", "Sort by" to "الترتيب",
        "Show" to "عرض", "Space" to "مسافة", "Delete" to "حذف",
        "Clear" to "مسح", "System keyboard" to "لوحة مفاتيح النظام", "What's new" to "ما الجديد",
        // v1.7
        "Stop download" to "إيقاف التنزيل",
        "Couldn't check for updates. Check the connection and try again." to "تعذّر البحث عن تحديثات. تحقّق من الاتصال وحاول مجدداً.",
        "Couldn't open the installer" to "تعذّر فتح أداة التثبيت",
        "Download was interrupted, try again" to "انقطع التنزيل، حاول مجدداً",
        "Intro skipped · press ◀ to undo" to "تم تخطي المقدمة · اضغط ◀ للتراجع",
        "No playable files for this title" to "لا توجد ملفات قابلة للتشغيل لهذا العنوان",
        "Can't reach Cinemana. Check the connection and try again." to "تعذّر الوصول إلى سينمانا. تحقّق من الاتصال وحاول مجدداً.",
        "Couldn't load this video" to "تعذّر تحميل هذا الفيديو",
        "Cinemana couldn't send this video right now. Try again later." to "تعذّر على سينمانا إرسال هذا الفيديو الآن. حاول لاحقاً.",
        "This TV can't play this video's format." to "لا يستطيع هذا التلفاز تشغيل صيغة هذا الفيديو.",
        "Something went wrong while playing." to "حدث خطأ أثناء التشغيل.",
        "No connection to Cinemana. Check your internet (Cinemana is only reachable on supported Iraqi networks)." to
            "لا يوجد اتصال بسينمانا. تحقّق من الإنترنت (سينمانا متاحة فقط على الشبكات العراقية المدعومة).",
        "Cinemana took too long to respond. Try again." to "تأخّرت سينمانا في الرد. حاول مجدداً.",
        "Cinemana isn't answering right now. Try again in a moment." to "سينمانا لا تستجيب الآن. حاول بعد قليل.",
        "Cinemana sent an empty answer. Try again in a moment." to "أرسلت سينمانا رداً فارغاً. حاول بعد قليل.",
        "Something went wrong" to "حدث خطأ ما",
        "Scene skipped" to "تم تخطي مشهد", "Skip inappropriate scenes" to "تخطي المشاهد غير اللائقة",
        // Settings → Playback: matching the TV's refresh rate (#257)
        "Match the video's frame rate" to "مطابقة معدّل إطارات الفيديو",
        "Playback details" to "تفاصيل التشغيل",
        "Picture, frame rate, dropped frames and loading, on screen" to "الصورة ومعدل الإطارات والإطارات المفقودة والتحميل، على الشاشة",
        "Video" to "الفيديو", "Screen" to "الشاشة", "Dropped frames" to "إطارات مفقودة", "Loaded ahead" to "محمّل مسبقاً",
        "On the TV" to "على التلفاز", "Download speed" to "سرعة التنزيل", "nothing downloading" to "لا يُنزَّل شيء الآن", "Picture in" to "ظهور الصورة خلال", "file open:" to "فتح الملف:",
        "Stops to load" to "توقفات للتحميل", "all of the rest" to "كل ما تبقى", "This TV" to "هذا التلفاز",
        "As the TV is set" to "حسب إعداد التلفاز", "Always" to "دائماً",
        "Smoother films: turn on Match Original Frame Rate in the Fire TV's Display settings" to
            "أفلام أكثر سلاسة: فعّل Match Original Frame Rate في إعدادات العرض في Fire TV",
        "This TV can't keep up: switched to" to "هذا التلفاز لا يواكب الفيديو: تم التبديل إلى", "Cinemana didn't send it: switched to" to "لم يرسله سينمانا: تم التبديل إلى", "This TV can't play it: switched to" to "هذا التلفاز لا يشغّله: تم التبديل إلى",
        // Settings → About → Performance (test builds: perf/PerfReport.kt)
        "Performance" to "الأداء",
        "Speed, memory, pictures and internet, measured on this TV" to "السرعة والذاكرة والصور والإنترنت، مقيسة على هذا التلفاز",
        "Press OK again to reset" to "اضغط OK مرة أخرى للتصفير",
        "in use for" to "مدة الاستخدام",
        "All pages" to "كل الصفحات",
        "A title's page" to "صفحة العنوان",
        "Player" to "المشغّل",
        "Person" to "صفحة شخص",
        "Lists" to "القوائم",
        "typical" to "المعتاد",
        "worst" to "الأسوأ",
        "Starting, until Home answers" to "التشغيل حتى تستجيب الرئيسية",
        "Cold (app closed)" to "بارد (التطبيق مغلق)",
        "Warm (app in memory)" to "دافئ (التطبيق في الذاكرة)",
        "Coming back to it" to "العودة إليه",
        "The last cold start" to "آخر تشغيل بارد",
        "Window made" to "إنشاء النافذة",
        "First picture" to "أول صورة",
        "Home's rows" to "صفوف الرئيسية",
        "Ready for the remote" to "جاهز لجهاز التحكم",
        "Answering the remote" to "الاستجابة لجهاز التحكم",
        "Arrow to picture" to "من السهم إلى الصورة",
        "Opening a page" to "فتح صفحة",
        "Presses counted" to "الضغطات المحسوبة",
        "Smoothness" to "السلاسة",
        "Frames" to "الإطارات",
        "Slow" to "بطيئة",
        "Missed" to "فائتة",
        "Worst" to "الأسوأ",
        "While moving" to "أثناء التنقل",
        "Froze over 0.7 s" to "تجمّد أكثر من 0.7 s",
        "Memory and long use" to "الذاكرة والاستخدام الطويل",
        "Memory (now, highest)" to "الذاكرة (الآن، الأعلى)",
        "The app's own" to "ذاكرة التطبيق",
        "Outside its limit" to "خارج حدّه",
        "In all, on the TV" to "المجموع على التلفاز",
        "Of it, graphics" to "منها الرسوميات",
        "Memory clean-ups" to "تنظيف الذاكرة",
        "How many" to "العدد",
        "Took in all" to "استغرق إجمالاً",
        "Held the app up" to "أوقف التطبيق",
        "Processor" to "المعالج",
        "The app (100 % is one core)" to "التطبيق (100 % نواة واحدة)",
        "Of it, this measuring" to "منه هذا القياس",
        "Threads" to "المسارات",
        "Over the session" to "خلال الجلسة",
        "Until" to "حتى",
        "In all" to "المجموع",
        "Internet" to "الإنترنت",
        "Pictures and internet" to "الصور والإنترنت",
        "Pictures: where they came from" to "الصور: من أين جاءت",
        "Asked" to "الطلبات",
        "The TV" to "التلفاز",
        "Failed" to "فشلت",
        "Typical" to "المعتاد",
        "Kept pictures" to "الصور المحفوظة",
        "In memory" to "في الذاكرة",
        "Size" to "الحجم",
        "From the TV" to "من التلفاز",
        "Asked again within 10 minutes" to "طُلبت مجدداً خلال 10 دقائق",
        "New connections" to "اتصالات جديدة",
        "Cards" to "البطاقات",
        "Backgrounds" to "الخلفيات",
        "Made ahead" to "محضّرة مسبقاً",
        "Videos" to "الفيديو",
        "TMDB, TVmaze" to "TMDB وTVmaze",
        "Memory" to "الذاكرة", "Decoder" to "مفكّك الترميز", "Frame rate match" to "مطابقة معدل الإطارات", "The TV offers" to "ما يتيحه التلفاز", "Quality changed" to "تغيّرت الجودة",
        "the TV's chip" to "شريحة التلفاز", "software" to "برمجي", "can't keep up" to "لا يواكب الفيديو",
        "picked by you" to "اخترتها بنفسك", "preferred:" to "المفضّلة:", "from Play:" to "منذ الضغط على تشغيل:", "in the background:" to "في الخلفية:",
        "matched" to "متطابق", "no: off in the app's Settings" to "لا: متوقفة في إعدادات التطبيق", "no: choose Always in the app's Settings" to "لا: اختر «دائماً» في إعدادات التطبيق",
        "no: the TV has no rate for this video" to "لا: ليس في التلفاز معدل يناسب هذا الفيديو", "asked for" to "طُلب", "no: the TV didn't switch to" to "لا: لم ينتقل التلفاز إلى",
        "its Match Original Frame Rate setting" to "إعداده Match Original Frame Rate",
        "Smoother films: your TV's Match content frame rate setting decides" to
            "أفلام أكثر سلاسة: يقرّر ذلك إعداد «مطابقة معدّل إطارات المحتوى» في تلفازك",
        "The screen switches to each video's rate (it may go black for a moment)" to
            "تتحوّل الشاشة إلى معدّل كل فيديو (قد تُظلم لحظة)",
        "The screen stays as it is" to "تبقى الشاشة كما هي",
        "Scenes Cinemana marks as unsuitable for families" to "مشاهد تحددها سينمانا كغير مناسبة للعائلة",
        "Scenes Cinemana marks as unsuitable for families are skipped, on titles that have them" to
            "تُتخطّى المشاهد التي تحددها سينمانا كغير مناسبة للعائلة، في العناوين التي تحتويها",
        "No movies for" to "لا أفلام تطابق", "No series for" to "لا مسلسلات تطابق",
        "Shows that skip intros" to "مسلسلات تتخطى مقدماتها تلقائياً",
        "Skip this show's intros" to "تخطي مقدمات هذا المسلسل",
        "None. While watching a show, turn it on in More → “Skip this show's intros”." to
            "لا يوجد. أثناء مشاهدة مسلسل، فعّله من المزيد ← «تخطي مقدمات هذا المسلسل».",
        "Untitled show" to "مسلسل",
        // v1.8
        "Keep typing to search" to "تابع الكتابة للبحث",
        // v1.10
        "Cinemana closed unexpectedly" to "أُغلق سينمانا بشكل غير متوقع",
        "A photo of this screen helps fix it." to "صورة لهذه الشاشة تساعد على إصلاح المشكلة.",
        "OK" to "حسناً",
        // v1.14
        "Credits" to "المصادر",
        "Pictures" to "الصور", "Sharp backgrounds" to "خلفيات واضحة",
        "Clear full-size background pictures for movies and shows. Off: Cinemana's own picture." to "صور خلفية واضحة بالحجم الكامل للأفلام والمسلسلات. عند الإيقاف: صورة سينمانا نفسها.",
        "Change background pictures" to "تبديل صور الخلفية",
        "Needs sharp backgrounds" to "يتطلب الخلفيات الواضحة",
        "Several pictures take turns" to "عدة صور تتبدّل",
        "Change every" to "التبديل كل", "seconds" to "ثانية",
        "Needs pictures that take turns" to "يتطلب تبديل الصور",

        "Episode names and show pictures: TVmaze (tvmaze.com), CC BY-SA." to "أسماء الحلقات وصور المسلسلات: TVmaze (tvmaze.com)، CC BY-SA.",
        // v1.15
        "One picture, a different one each time" to "صورة واحدة، مختلفة في كل مرة",
        "TMDB pictures" to "صور TMDB", "Working" to "يعمل",
        "No key in this version" to "لا يوجد مفتاح في هذا الإصدار", "Key not accepted" to "المفتاح غير مقبول",
        "Pictures blocked" to "الصور محجوبة", "Can't reach TMDB" to "تعذّر الوصول إلى TMDB",
        "The TMDB_API_KEY secret didn't reach the build (check build.yml on GitHub)" to "المفتاح TMDB_API_KEY لم يصل إلى البناء (تحقق من build.yml على GitHub)",
        "Check the TMDB_API_KEY secret on GitHub" to "تحقق من المفتاح TMDB_API_KEY على GitHub",
        "TMDB answers, but its pictures can't be downloaded on this network" to "TMDB يستجيب، لكن لا يمكن تنزيل صوره على هذه الشبكة",
        "OK: check again" to "OK: إعادة الفحص",
        // v1.16

        // v1.20
        "Mark as watched" to "تحديد كمُشاهَدة", "Mark as not watched" to "تحديد كغير مُشاهَدة",
        "Marked as watched" to "تم التحديد كمُشاهَدة", "Marked as not watched" to "تم التحديد كغير مُشاهَدة",
        // v1.27: trailers
        "Trailer" to "الإعلان", "Couldn't play the trailer" to "تعذّر تشغيل الإعلان", "Opening YouTube…" to "جارٍ فتح يوتيوب…",
        // v1.34: search, card pictures
        "Nothing found for" to "لم يُعثر على شيء لـ",
        "Try fewer words, or check the spelling." to "جرّب كلمات أقل، أو تحقّق من الإملاء.",
        "Sharp card pictures" to "صور واضحة للبطاقات",
        "Wide pictures with the title on them, and logos (TMDB). Off: cards made from Cinemana's own posters." to
            "صور عريضة يظهر عليها اسم العمل، وشعاراته (TMDB). عند الإيقاف: بطاقات من ملصقات سينمانا نفسها.",
        "Card pictures, logos and backgrounds come from here" to "صور البطاقات والشعارات والخلفيات تأتي من هنا",
        // v1.36: the design everywhere, pictures, progress
        "Your Shabakaty account" to "حسابك في شبكتي",
        "The official Cinemana app announces new episodes of these series" to "يُعلن تطبيق سينمانا الرسمي عن الحلقات الجديدة لهذه المسلسلات",
        "How videos play" to "طريقة تشغيل الفيديو",
        "How subtitles look: the preview shows them as the player does" to "شكل الترجمة: المعاينة تعرضها كما يعرضها المشغّل",
        "Where the cards' and pages' pictures come from" to "مصدر صور البطاقات والصفحات",
        "Which rows Home shows, and in what order" to "الصفوف التي تعرضها الرئيسية وترتيبها",
        "The app's language, the titles' names, and what is shown" to "لغة التطبيق، وأسماء الأعمال، وما يُعرض",
        "This version, updates and credits" to "هذا الإصدار، والتحديثات، والمصادر",
        "Check titles on pictures" to "التحقق من الأسماء على الصور",
        "Avoids missing or doubled titles on cards." to "يمنع غياب اسم العمل أو تكراره على البطاقات.",
        "Needs sharp card pictures" to "يتطلب صوراً واضحة للبطاقات",
        "Popular now" to "رائج الآن",
        "of" to "من", "episodes watched" to "حلقة مُشاهَدة", "All %d episodes watched" to "تمت مشاهدة الحلقات الـ%d كلها",
        // v1.38: the About panel
        "About" to "عن العمل", "OK: more" to "OK: المزيد", "Year" to "السنة", "Length" to "المدة", "Genres" to "النوع",
        "Rating" to "التقييم", "English" to "إنجليزي", "Dubbed into Arabic" to "مدبلج إلى العربية", "episodes" to "حلقة",
        // v1.39: weak internet
        "Reconnecting…" to "جارٍ إعادة الاتصال…",
        // v1.40
        "Change picture" to "تغيير الصورة", "Picture: automatic" to "الصورة: تلقائية", "Picture" to "الصورة",
        "Episode names" to "أسماء الحلقات", "Automatic" to "تلقائي", "In order" to "بالترتيب", "As numbered" to "حسب الترقيم",
        // v1.42: About's Pictures line
        "Not found on TMDB" to "غير موجود على TMDB", "TMDB didn't answer" to "لم يستجب TMDB",
        "Saved on the TV" to "محفوظة على التلفاز", "wide" to "عريضة",
        "The title page's pictures" to "صور صفحة العنوان",
        // login
        "for Android TV" to "لأجهزة أندرويد TV", "Sign in with your Shabakaty account." to "سجّل الدخول بحساب شبكتي.",
        "Username" to "اسم المستخدم", "Password" to "كلمة المرور", "Skip for now" to "تخطٍ الآن", "Signing in…" to "جارٍ تسجيل الدخول…",
    )
}

/** Translate an interface phrase (English in, current language out). */
fun t(en: String): String = if (Strings.arabic) Strings.ar[en] ?: en else en
