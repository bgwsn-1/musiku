package app.musiku.i18n

import android.content.Context
import android.content.res.Configuration
import android.os.LocaleList
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalConfiguration
import java.util.Locale

enum class AppLanguage(
    val code: String,
    val nativeName: String,
    val englishName: String,
) {
    SYSTEM("", "System Default", "Follow system language"),
    ID("id", "Bahasa Indonesia", "Indonesian"),
    EN("en", "English", "English"),
    JA("ja", "日本語", "Japanese"),
    KO("ko", "한국어", "Korean"),
    ZH("zh", "中文", "Chinese"),
    ES("es", "Español", "Spanish"),
    FR("fr", "Français", "French"),
    DE("de", "Deutsch", "German"),
    AR("ar", "العربية", "Arabic"),
    ;

    fun toLocale(): Locale = when (this) {
        SYSTEM -> LocaleList.getDefault().get(0) ?: Locale.getDefault()
        ID -> Locale("in", "ID")
        else -> Locale.forLanguageTag(code)
    }

    companion object {
        private const val PREFS = "musiku_lang"
        private const val KEY = "code"

        fun getSaved(context: Context): AppLanguage {
            val code = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "") ?: ""
            return entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: SYSTEM
        }

        fun save(context: Context, lang: AppLanguage) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY, lang.code)
                .apply()
        }

        fun wrapContext(base: Context): Context {
            val lang = getSaved(base)
            if (lang == SYSTEM) return base
            val locale = lang.toLocale()
            Locale.setDefault(locale)
            val config = Configuration(base.resources.configuration)
            config.setLocale(locale)
            config.setLocales(LocaleList(locale))
            config.setLayoutDirection(locale)
            return base.createConfigurationContext(config)
        }

        fun fromLocale(locale: Locale): AppLanguage {
            val tag = locale.language.lowercase()
            return when (tag) {
                "id", "in" -> ID
                "en" -> EN
                "ja" -> JA
                "ko" -> KO
                "zh" -> ZH
                "es" -> ES
                "fr" -> FR
                "de" -> DE
                "ar" -> AR
                else -> EN
            }
        }
    }
}

data class UiStrings(
    val settingsTitle: String,
    val accountSection: String,
    val playbackSection: String,
    val appearanceSection: String,
    val historySection: String,
    val aboutSection: String,
    val playerDesign: String,
    val language: String,
    val languageSubtitle: String,
    val lowDeviceMode: String,
    val lowDeviceSubtitle: String,
    val artistVideo: String,
    val artistVideoSubtitle: String,
    val saveHistory: String,
    val saveHistorySubtitle: String,
    val songInfoTitle: String,
    val infoSongTitle: String,
    val infoArtist: String,
    val infoAlbum: String,
    val infoDuration: String,
    val infoAudioSource: String,
    val infoAudioOutput: String,
    val infoLosslessDetail: String,
    val notPlayedYet: String,
    val close: String,
    val cancel: String,
)

object AppStrings {
    val current: UiStrings
        @Composable
        @ReadOnlyComposable
        get() {
            val locale = LocalConfiguration.current.locales.get(0) ?: Locale.getDefault()
            return forLanguage(AppLanguage.fromLocale(locale))
        }

    fun forLanguage(lang: AppLanguage): UiStrings = when (lang) {
        AppLanguage.ID, AppLanguage.SYSTEM -> UiStrings(
            settingsTitle = "Setelan",
            accountSection = "Akun",
            playbackSection = "Pemutaran",
            appearanceSection = "Tampilan",
            historySection = "Riwayat",
            aboutSection = "Tentang",
            playerDesign = "Desain pemutar",
            language = "Bahasa",
            languageSubtitle = "Pilih bahasa aplikasi",
            lowDeviceMode = "Mode perangkat rendah",
            lowDeviceSubtitle = "Matikan liquid glass & blur agar lebih ringan",
            artistVideo = "Video artis",
            artistVideoSubtitle = "Artwork bergerak di header artis. Dilewati di data seluler.",
            saveHistory = "Simpan riwayat",
            saveHistorySubtitle = "Lagu dicatat setelah 30 detik atau setengah durasi",
            songInfoTitle = "Info lagu",
            infoSongTitle = "Judul",
            infoArtist = "Artis",
            infoAlbum = "Album",
            infoDuration = "Durasi",
            infoAudioSource = "Sumber audio",
            infoAudioOutput = "Audio output",
            infoLosslessDetail = "Detail Lossless",
            notPlayedYet = "Belum diputar",
            close = "Tutup",
            cancel = "Batal",
        )
        AppLanguage.EN -> UiStrings(
            settingsTitle = "Settings",
            accountSection = "Account",
            playbackSection = "Playback",
            appearanceSection = "Appearance",
            historySection = "History",
            aboutSection = "About",
            playerDesign = "Player design",
            language = "Language",
            languageSubtitle = "Choose app display language",
            lowDeviceMode = "Low-end device mode",
            lowDeviceSubtitle = "Disable liquid glass & blur for lighter performance",
            artistVideo = "Artist video",
            artistVideoSubtitle = "Animated artwork on artist headers. Skipped on mobile data.",
            saveHistory = "Save history",
            saveHistorySubtitle = "Tracks are logged after 30 seconds or half duration",
            songInfoTitle = "Song Info",
            infoSongTitle = "Title",
            infoArtist = "Artist",
            infoAlbum = "Album",
            infoDuration = "Duration",
            infoAudioSource = "Audio source",
            infoAudioOutput = "Audio output",
            infoLosslessDetail = "Lossless detail",
            notPlayedYet = "Not played yet",
            close = "Close",
            cancel = "Cancel",
        )
        AppLanguage.JA -> UiStrings(
            settingsTitle = "設定",
            accountSection = "アカウント",
            playbackSection = "再生",
            appearanceSection = "外観",
            historySection = "履歴",
            aboutSection = "このアプリについて",
            playerDesign = "プレーヤーのデザイン",
            language = "言語",
            languageSubtitle = "アプリの表示言語を選択",
            lowDeviceMode = "軽量モード",
            lowDeviceSubtitle = "液体ガラスとブラーを無効にして軽量化",
            artistVideo = "アーティストビデオ",
            artistVideoSubtitle = "アーティストヘッダーの動くアートワーク（モバイル通信時はスキップ）",
            saveHistory = "履歴を保存",
            saveHistorySubtitle = "30秒または曲の半分再生で記録",
            songInfoTitle = "曲の情報",
            infoSongTitle = "タイトル",
            infoArtist = "アーティスト",
            infoAlbum = "アルバム",
            infoDuration = "再生時間",
            infoAudioSource = "オーディオソース",
            infoAudioOutput = "オーディオ出力",
            infoLosslessDetail = "ロスレス詳細",
            notPlayedYet = "未再生",
            close = "閉じる",
            cancel = "キャンセル",
        )
        AppLanguage.KO -> UiStrings(
            settingsTitle = "설정",
            accountSection = "계정",
            playbackSection = "재생",
            appearanceSection = "화면",
            historySection = "기록",
            aboutSection = "정보",
            playerDesign = "플레이어 디자인",
            language = "언어",
            languageSubtitle = "앱 표시 언어 선택",
            lowDeviceMode = "저사양 기기 모드",
            lowDeviceSubtitle = "리퀴드 글래스 및 블러 효과 끄기",
            artistVideo = "아티스트 비디오",
            artistVideoSubtitle = "아티스트 헤더의 움직이는 아트워크 (모바일 데이터 시 건너뜀)",
            saveHistory = "재생 기록 저장",
            saveHistorySubtitle = "30초 또는 절반 재생 시 기록됨",
            songInfoTitle = "곡 정보",
            infoSongTitle = "제목",
            infoArtist = "아티스트",
            infoAlbum = "앨범",
            infoDuration = "재생 시간",
            infoAudioSource = "오디오 소스",
            infoAudioOutput = "오디오 출력",
            infoLosslessDetail = "무손실 세부 정보",
            notPlayedYet = "아직 재생되지 않음",
            close = "닫기",
            cancel = "취소",
        )
        AppLanguage.ZH -> UiStrings(
            settingsTitle = "设置",
            accountSection = "账户",
            playbackSection = "播放",
            appearanceSection = "外观",
            historySection = "历史记录",
            aboutSection = "关于",
            playerDesign = "播放器样式",
            language = "语言",
            languageSubtitle = "选择应用显示语言",
            lowDeviceMode = "低配设备模式",
            lowDeviceSubtitle = "关闭液态玻璃与模糊以提升流畅度",
            artistVideo = "艺人动态封面",
            artistVideoSubtitle = "艺人页面顶部动态封面（移动数据下跳过）",
            saveHistory = "保存播放历史",
            saveHistorySubtitle = "播放满 30 秒或一半时长后记录",
            songInfoTitle = "歌曲信息",
            infoSongTitle = "标题",
            infoArtist = "艺人",
            infoAlbum = "专辑",
            infoDuration = "时长",
            infoAudioSource = "音频来源",
            infoAudioOutput = "音频输出",
            infoLosslessDetail = "无损详情",
            notPlayedYet = "尚未播放",
            close = "关闭",
            cancel = "取消",
        )
        AppLanguage.ES -> UiStrings(
            settingsTitle = "Ajustes",
            accountSection = "Cuenta",
            playbackSection = "Reproducción",
            appearanceSection = "Apariencia",
            historySection = "Historial",
            aboutSection = "Acerca de",
            playerDesign = "Diseño del reproductor",
            language = "Idioma",
            languageSubtitle = "Elegir el idioma de la aplicación",
            lowDeviceMode = "Modo dispositivo básico",
            lowDeviceSubtitle = "Desactiva el cristal líquido y el desenfoque",
            artistVideo = "Video del artista",
            artistVideoSubtitle = "Portada animada del artista. Se omite con datos móviles.",
            saveHistory = "Guardar historial",
            saveHistorySubtitle = "Se registra tras 30 segundos o la mitad de la canción",
            songInfoTitle = "Info de la canción",
            infoSongTitle = "Título",
            infoArtist = "Artista",
            infoAlbum = "Álbum",
            infoDuration = "Duración",
            infoAudioSource = "Fuente de audio",
            infoAudioOutput = "Salida de audio",
            infoLosslessDetail = "Detalle Lossless",
            notPlayedYet = "Aún no reproducida",
            close = "Cerrar",
            cancel = "Cancelar",
        )
        AppLanguage.FR -> UiStrings(
            settingsTitle = "Réglages",
            accountSection = "Compte",
            playbackSection = "Lecture",
            appearanceSection = "Apparence",
            historySection = "Historique",
            aboutSection = "À propos",
            playerDesign = "Style du lecteur",
            language = "Langue",
            languageSubtitle = "Choisir la langue de l'application",
            lowDeviceMode = "Mode appareil modeste",
            lowDeviceSubtitle = "Désactive le verre liquide et le flou",
            artistVideo = "Vidéo de l'artiste",
            artistVideoSubtitle = "Pochette animée sur la page artiste. Ignorée en 4G/5G.",
            saveHistory = "Enregistrer l'historique",
            saveHistorySubtitle = "Enregistré après 30 secondes ou la moitié du titre",
            songInfoTitle = "Infos du titre",
            infoSongTitle = "Titre",
            infoArtist = "Artiste",
            infoAlbum = "Album",
            infoDuration = "Durée",
            infoAudioSource = "Source audio",
            infoAudioOutput = "Sortie audio",
            infoLosslessDetail = "Détail Lossless",
            notPlayedYet = "Pas encore lu",
            close = "Fermer",
            cancel = "Annuler",
        )
        AppLanguage.DE -> UiStrings(
            settingsTitle = "Einstellungen",
            accountSection = "Konto",
            playbackSection = "Wiedergabe",
            appearanceSection = "Darstellung",
            historySection = "Verlauf",
            aboutSection = "Über",
            playerDesign = "Player-Design",
            language = "Sprache",
            languageSubtitle = "App-Sprache auswählen",
            lowDeviceMode = "Basis-Gerätemodus",
            lowDeviceSubtitle = "Deaktiviert Liquid Glass & Unschärfe für mehr Leistung",
            artistVideo = "Künstlervideo",
            artistVideoSubtitle = "Animiertes Artwork im Künstler-Header. Im Mobilfunk übersprungen.",
            saveHistory = "Verlauf speichern",
            saveHistorySubtitle = "Wird nach 30 Sekunden oder halber Dauer erfasst",
            songInfoTitle = "Titelinfo",
            infoSongTitle = "Titel",
            infoArtist = "Künstler",
            infoAlbum = "Album",
            infoDuration = "Dauer",
            infoAudioSource = "Audioquelle",
            infoAudioOutput = "Audioausgabe",
            infoLosslessDetail = "Lossless-Details",
            notPlayedYet = "Noch nicht abgespielt",
            close = "Schließen",
            cancel = "Abbrechen",
        )
        AppLanguage.AR -> UiStrings(
            settingsTitle = "الإعدادات",
            accountSection = "الحساب",
            playbackSection = "التشغيل",
            appearanceSection = "المظهر",
            historySection = "السجل",
            aboutSection = "حول",
            playerDesign = "تصميم المشغل",
            language = "اللغة",
            languageSubtitle = "اختر لغة التطبيق",
            lowDeviceMode = "وضع الأجهزة الضعيفة",
            lowDeviceSubtitle = "تعطيل الزجاج السائل والضبابية لأداء أخف",
            artistVideo = "فيديو الفنان",
            artistVideoSubtitle = "غلاف متحرك في صفحة الفنان (يُتخطى على بيانات الجوال)",
            saveHistory = "حفظ السجل",
            saveHistorySubtitle = "يُسجل بعد 30 ثانية أو نصف المدة",
            songInfoTitle = "معلومات الأغنية",
            infoSongTitle = "العنوان",
            infoArtist = "الفنان",
            infoAlbum = "الألبوم",
            infoDuration = "المدة",
            infoAudioSource = "مصدر الصوت",
            infoAudioOutput = "مخرج الصوت",
            infoLosslessDetail = "تفاصيل Lossless",
            notPlayedYet = "لم يتم التشغيل بعد",
            close = "إغلاق",
            cancel = "إلغاء",
        )
    }
}
