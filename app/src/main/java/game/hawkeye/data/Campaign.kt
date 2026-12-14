package game.hawkeye.data

/**
 * Campaign definition. All scenarios are fictional training exercises.
 * Text is kept bilingual so the UI can pick the active language.
 */
enum class Difficulty { EASY, MEDIUM, HARD, EXPERT }

data class Stage(
    val index: Int,
    val titleAr: String,
    val titleEn: String,
    val briefAr: String,
    val briefEn: String,
    val waves: Int,
    val targetsPerWave: Int,
    val civiliansPerWave: Int,
    val timeLimitSec: Int,
    val targetLifetimeSec: Float,
    val difficulty: Difficulty,
    val sunset: Boolean,
    val fogDensity: Float
) {
    fun title(arabic: Boolean) = if (arabic) titleAr else titleEn
    fun brief(arabic: Boolean) = if (arabic) briefAr else briefEn
}

object Campaign {

    val stages: List<Stage> = listOf(
        Stage(
            1, "شارع الفرات", "Euphrates Street",
            "تدريب أساسي على التصويب في شارع رئيسي هادئ. الأهداف ثابتة وقريبة.",
            "Basic aiming drill on a quiet main street. Targets are static and close.",
            waves = 2, targetsPerWave = 3, civiliansPerWave = 1, timeLimitSec = 150,
            targetLifetimeSec = 14f, difficulty = Difficulty.EASY, sunset = false, fogDensity = 0.15f
        ),
        Stage(
            2, "أزقة السوق", "Market Alleys",
            "أهداف تظهر على الأسطح وأزقة ضيقة. مدنيون يعبرون المشهد.",
            "Targets appear on rooftops and narrow alleys. Civilians cross the scene.",
            waves = 3, targetsPerWave = 3, civiliansPerWave = 2, timeLimitSec = 165,
            targetLifetimeSec = 12f, difficulty = Difficulty.EASY, sunset = false, fogDensity = 0.18f
        ),
        Stage(
            3, "برج الساعة", "Clock Tower",
            "مسافات أطول ورياح خفيفة. استخدم التركيز لتثبيت التصويب.",
            "Longer ranges with light wind. Use focus mode to steady the shot.",
            waves = 3, targetsPerWave = 4, civiliansPerWave = 2, timeLimitSec = 180,
            targetLifetimeSec = 11f, difficulty = Difficulty.MEDIUM, sunset = false, fogDensity = 0.22f
        ),
        Stage(
            4, "غروب الفرات", "Euphrates Sunset",
            "إضاءة منخفضة وظلال طويلة. الأهداف تتحرك بين النوافذ.",
            "Low light and long shadows. Targets move between windows.",
            waves = 3, targetsPerWave = 4, civiliansPerWave = 3, timeLimitSec = 180,
            targetLifetimeSec = 10f, difficulty = Difficulty.MEDIUM, sunset = true, fogDensity = 0.3f
        ),
        Stage(
            5, "الميدان القديم", "Old Square",
            "موجات متتابعة بفترات قصيرة. الحفاظ على الدقة أهم من السرعة.",
            "Fast consecutive waves. Accuracy matters more than speed.",
            waves = 4, targetsPerWave = 4, civiliansPerWave = 3, timeLimitSec = 210,
            targetLifetimeSec = 9f, difficulty = Difficulty.HARD, sunset = true, fogDensity = 0.34f
        ),
        Stage(
            6, "سوق الحبوب", "Grain Market",
            "مدنيون كثر بين الأهداف. أي إصابة مدنية تُفشل المهمة.",
            "Many civilians mixed with targets. Any civilian hit fails the mission.",
            waves = 4, targetsPerWave = 5, civiliansPerWave = 4, timeLimitSec = 210,
            targetLifetimeSec = 8.5f, difficulty = Difficulty.HARD, sunset = false, fogDensity = 0.28f
        ),
        Stage(
            7, "ليل المدينة", "City Night",
            "مشهد ليلي بإضاءة صناعية. الأهداف تظهر لفترات قصيرة.",
            "Night scene with artificial light. Targets appear briefly.",
            waves = 4, targetsPerWave = 5, civiliansPerWave = 4, timeLimitSec = 225,
            targetLifetimeSec = 8f, difficulty = Difficulty.EXPERT, sunset = true, fogDensity = 0.4f
        ),
        Stage(
            8, "عين الصقر", "Hawk Eye",
            "الاختبار النهائي: مسافات قصوى، موجة أخيرة مكثفة، وهامش خطأ ضيق.",
            "Final exam: maximum range, a dense last wave, and no room for error.",
            waves = 5, targetsPerWave = 6, civiliansPerWave = 5, timeLimitSec = 260,
            targetLifetimeSec = 7.5f, difficulty = Difficulty.EXPERT, sunset = true, fogDensity = 0.45f
        )
    )

    fun stage(index: Int): Stage = stages.first { it.index == index }
}
