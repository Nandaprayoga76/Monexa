/**
 * Model dan data contoh lokal untuk mode pratinjau antarmuka 5 tab (belum terhubung ke backend).
 */
package com.cashflow.app.ui.preview

import androidx.compose.ui.graphics.Color
import com.cashflow.app.core.config.AppConfig
import com.cashflow.app.core.format.DateFormatter
import com.cashflow.app.ui.theme.LagoonColors
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val ID_LOCALE: Locale = Locale.forLanguageTag("id-ID")
private val FULL_DATE_PATTERN: DateTimeFormatter =
    DateTimeFormatter.ofPattern("EEEE, d MMM yyyy", ID_LOCALE)
private val MONTH_YEAR_PATTERN: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MMMM yyyy", ID_LOCALE)

enum class PreviewCategory(
    val label: String,
    val color: Color
) {
    MAKAN("Makan", LagoonColors.CategoryMakan),
    TRANSPORT("Transport", LagoonColors.CategoryTransport),
    BELANJA("Belanja", LagoonColors.CategoryBelanja),
    TAGIHAN("Tagihan", LagoonColors.CategoryTagihan),
    HIBURAN("Hiburan", LagoonColors.CategoryHiburan),
    PENDIDIKAN("Pendidikan", LagoonColors.CategoryPendidikan),
    KESEHATAN("Kesehatan", LagoonColors.CategoryKesehatan),
    LAINNYA("Lainnya", LagoonColors.CategoryLainnya),
    PEMASUKAN("Pemasukan", LagoonColors.CategoryIncome)
}

data class PreviewTransaction(
    val id: Int,
    val title: String,
    val amountRp: Long,
    val category: PreviewCategory,
    val date: LocalDate,
    val timeWib: String,
    val note: String,
    val isIncome: Boolean = false,
    val isCoffee: Boolean = false
)

enum class GoalIconKind {
    PLANE,
    LAPTOP,
    SHIELD
}

data class PreviewGoal(
    val id: Int,
    val title: String,
    val savedRp: Long,
    val targetRp: Long,
    val dueDate: LocalDate,
    val iconKind: GoalIconKind
) {
    val progressPercent: Int
        get() = if (targetRp <= 0L) 0 else ((savedRp * 100L) / targetRp).toInt().coerceIn(0, 100)

    val dueMonthLabel: String
        get() = dueDate.format(MONTH_YEAR_PATTERN)
}

enum class LessonIconKind {
    MONEY,
    SHIELD,
    CART,
    AGENT
}

data class PreviewLessonFrame(
    val headline: String,
    val body: String
)

data class PreviewLesson(
    val id: Int,
    val title: String,
    val durationLabel: String,
    val backgroundColor: Color,
    val iconKind: LessonIconKind,
    val completed: Boolean,
    val frames: List<PreviewLessonFrame>
)

object LagoonSampleData {
    const val PROFILE_NAME = "Nanda Prayoga"
    const val DEFAULT_REMINDER_TIME = "20.00"
    const val DEFAULT_PERIOD_DAYS = 7
    const val DEFAULT_BALANCE_RP = 500_000L
    const val DEFAULT_RENT_RP = 350_000L
    const val DEFAULT_RESERVE_RP = 100_000L
    const val DEFAULT_SAFE_CAP_RP = 50_000L
    const val DEFAULT_CHECK_AMOUNT_RP = 200_000L
    const val SAMPLE_USER_QUESTION = "Hari ini habis berapa?"

    fun formatFullDate(date: LocalDate): String = date.format(FULL_DATE_PATTERN)

    fun todayTransactions(): List<PreviewTransaction> {
        val today = DateFormatter.todayJakarta()
        return listOf(
            PreviewTransaction(
                id = 1,
                title = "Toko Buku",
                amountRp = 24_000L,
                category = PreviewCategory.BELANJA,
                date = today,
                timeWib = "18.40",
                note = "Beli buku catatan dan alat tulis."
            ),
            PreviewTransaction(
                id = 2,
                title = "Ojek online",
                amountRp = 36_000L,
                category = PreviewCategory.TRANSPORT,
                date = today,
                timeWib = "16.10",
                note = "Perjalanan pulang dari kampus."
            ),
            PreviewTransaction(
                id = 3,
                title = "Warung Bu Sari",
                amountRp = 38_000L,
                category = PreviewCategory.MAKAN,
                date = today,
                timeWib = "12.30",
                note = "Makan siang."
            ),
            PreviewTransaction(
                id = 4,
                title = "Kopi Pagi",
                amountRp = 22_000L,
                category = PreviewCategory.MAKAN,
                date = today,
                timeWib = "08.15",
                note = "Es kopi sebelum berangkat.",
                isCoffee = true
            )
        )
    }

    fun goals(): List<PreviewGoal> {
        val today = DateFormatter.todayJakarta()
        return listOf(
            PreviewGoal(
                id = 1,
                title = "Liburan ke Jepang",
                savedRp = 3_400_000L,
                targetRp = 5_000_000L,
                dueDate = today.plusDays(100),
                iconKind = GoalIconKind.PLANE
            ),
            PreviewGoal(
                id = 2,
                title = "Laptop baru",
                savedRp = 900_000L,
                targetRp = 2_000_000L,
                dueDate = today.plusDays(150),
                iconKind = GoalIconKind.LAPTOP
            ),
            PreviewGoal(
                id = 3,
                title = "Dana darurat",
                savedRp = 4_100_000L,
                targetRp = 5_000_000L,
                dueDate = today.plusDays(200),
                iconKind = GoalIconKind.SHIELD
            )
        )
    }

    fun lessons(): List<PreviewLesson> = listOf(
        PreviewLesson(
            id = 0,
            title = "Gajian, bagi ke mana?",
            durationLabel = "00:16",
            backgroundColor = LagoonColors.LessonBgBlue,
            iconKind = LessonIconKind.MONEY,
            completed = true,
            frames = listOf(
                PreviewLessonFrame("Rp500.000", "Mulai dari saldo yang benar-benar tersedia."),
                PreviewLessonFrame("Rp350.000", "Pisahkan uang untuk membayar sewa besok."),
                PreviewLessonFrame("Rp100.000", "Lindungi cadangan untuk kebutuhan mendadak."),
                PreviewLessonFrame("Rp50.000", "Sisanya aman digunakan untuk belanja hari ini.")
            )
        ),
        PreviewLesson(
            id = 1,
            title = "Atur dana darurat",
            durationLabel = "00:16",
            backgroundColor = LagoonColors.LessonBgMint,
            iconKind = LessonIconKind.SHIELD,
            completed = false,
            frames = listOf(
                PreviewLessonFrame("Kenali kebutuhan", "Catat kebutuhan pokok setiap bulan."),
                PreviewLessonFrame("Buat target", "Sesuaikan jumlah cadangan dengan situasi kamu."),
                PreviewLessonFrame("Sisihkan rutin", "Mulai dengan nominal yang realistis."),
                PreviewLessonFrame("Evaluasi", "Periksa kembali kebutuhanmu secara berkala.")
            )
        ),
        PreviewLesson(
            id = 2,
            title = "Belanja tanpa impuls",
            durationLabel = "00:16",
            backgroundColor = LagoonColors.LessonBgSky,
            iconKind = LessonIconKind.CART,
            completed = false,
            frames = listOf(
                PreviewLessonFrame("Berhenti sebentar", "Apakah barang ini benar-benar diperlukan?"),
                PreviewLessonFrame("Cek anggaran", "Bandingkan harganya dengan uang yang tersedia."),
                PreviewLessonFrame("Lihat tagihan", "Perhitungkan kewajiban yang akan datang."),
                PreviewLessonFrame("Pilih dengan sadar", "Tunda pembelian jika cadangan akan terganggu.")
            )
        ),
        PreviewLesson(
            id = 3,
            title = "Kenali ${AppConfig.APP_NAME} Agent",
            durationLabel = "00:16",
            backgroundColor = LagoonColors.LessonBgAqua,
            iconKind = LessonIconKind.AGENT,
            completed = false,
            frames = listOf(
                PreviewLessonFrame("Tanya Agen", "Bisa belanja Rp200.000 hari ini?"),
                PreviewLessonFrame("Periksa angka", "Baca rincian saldo dan tagihan."),
                PreviewLessonFrame("Pilih alternatif", "Kurangi nominal atau tunda pembelian."),
                PreviewLessonFrame("Kamu memutuskan", "Setujui rencana yang sesuai dengan kebutuhanmu.")
            )
        )
    )
}
