package com.flowbox.feature.cloud.proxy

import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

object SubtitleEncodingTranscoder {

    data class TranscodedSubtitle(
        val bytes: ByteArray,
        val detectedEncoding: String,
        val transcoded: Boolean,
    )

    private val BIG5_CHARSET_NAMES = listOf("MS950", "Big5-HKSCS", "Big5")
    private val GBK_CHARSET_NAMES = listOf("GB18030", "GBK", "GB2312")

    private val TRADITIONAL_PREFERRED_CHARS: Set<Char> = (
        "的一是不了在人有我他這個們中來上大為和國地到以說時要就出會可也你對生能而子那得於著下自之年過發後作裡用道行所然家種事成方多經麼去法學如都同現當沒動面起看定天分還進好小部其些主樣理心她本前開但因只從想實日軍者意無力它與長把機十民第公此已工使情明性知全三又關點正業外將兩高間由問很最重並物手應戰向頭文體政美相見被利什二等產或新己制身果加西斯月話合回特代內信表化老給世位次度門任常先海通教兒原東聲提立及比員解水名真論處走義各入幾口認條平系氣題活爾更別打女變四神總何電數安少報才結反受目太量再感建務做接必場件計管期市直德資命山金指克許統區保至隊形社便空決治展馬科司五基眼書非則聽白卻界達光放強即像難且權思王象完設式色路記南品住告類求據程北邊死張該交規萬取拉格望覺術領共確傳師觀清麻" +
            "繁體字幕測試時間軸第集季語雙語特效區網雲端檔案下載播放「」『』，。！？：；、（）《》"
        ).toSet()

    private val SIMPLIFIED_PREFERRED_CHARS: Set<Char> = (
        "的一是不了在人有我他这个们中来上大为和国地到以说时要就出会对生能而子那得于着下自之年过后作里用道行所然家种事成方多经么去法学如同现当没动面起看定天分还进好小部其些主样理心她本前开但因只从想实日军者意无力它与长把机十民第公此已工使情明性知全三又关点正业外将两高间由问很最重并物手应战向头文体政美相见被利什二等产或新己制身果加西斯月话合回特代内信表化老给世位次度门任常先海通教儿原东声提立及比员解水名真论处走义各入几口认条平系气题活尔更别打女变四神总何电数安少报才结反受目太量再感建务做接必场件计管期市直德资命山金指克许统区保至队形社便空决治展马科司五基眼书非则听白却界达光放强即像难且权思王象完设式色路记南品住告类求据程北边死张该交规万取拉格望觉术领共确传师观清麻" +
            "简体字幕测试时间轴第集季语双语特效区网云端文件下载播放“”‘’，。！？：；、（）《》"
        ).toSet()

    private val TRADITIONAL_ONLY_HINT_CHARS: Set<Char> =
        "這們來個會為什沒對過還著嗎呢體國學開關點東車長書畫話聽見覺愛給從進當實發經現動問頭與雲端區網測試繁體雙語檔「」『』".toSet()

    private val SIMPLIFIED_ONLY_HINT_CHARS: Set<Char> =
        "这们来个会为什没对过还着吗呢体国学开关点东车长书画话听见觉爱给从进当实发经现动问头与云端区网测试简体双语档“”‘’".toSet()

    fun transcodeToUtf8IfNeeded(
        rawBytes: ByteArray,
        fileNameHint: String = "",
    ): TranscodedSubtitle {
        if (rawBytes.isEmpty()) {
            return TranscodedSubtitle(rawBytes, "UTF-8", transcoded = false)
        }

        // Check explicit BOM markers first
        if (rawBytes.size >= 3 &&
            rawBytes[0] == 0xEF.toByte() &&
            rawBytes[1] == 0xBB.toByte() &&
            rawBytes[2] == 0xBF.toByte()
        ) {
            val withoutBom = rawBytes.copyOfRange(3, rawBytes.size)
            if (isValidUtf8(withoutBom)) {
                return TranscodedSubtitle(withoutBom, "UTF-8-BOM", transcoded = true)
            }
        }
        if (rawBytes.size >= 2 && rawBytes[0] == 0xFF.toByte() && rawBytes[1] == 0xFE.toByte()) {
            val decoded = String(rawBytes, 2, rawBytes.size - 2, Charsets.UTF_16LE)
            return TranscodedSubtitle(decoded.toByteArray(Charsets.UTF_8), "UTF-16LE", transcoded = true)
        }
        if (rawBytes.size >= 2 && rawBytes[0] == 0xFE.toByte() && rawBytes[1] == 0xFF.toByte()) {
            val decoded = String(rawBytes, 2, rawBytes.size - 2, Charsets.UTF_16BE)
            return TranscodedSubtitle(decoded.toByteArray(Charsets.UTF_8), "UTF-16BE", transcoded = true)
        }

        if (isValidUtf8(rawBytes)) {
            return TranscodedSubtitle(rawBytes, "UTF-8", transcoded = false)
        }

        val lowerName = fileNameHint.lowercase()
        val big5HintBonus = if (
            lowerName.contains(".cht.") || lowerName.contains(".tc.") ||
            lowerName.contains("big5") || lowerName.contains("zh-tw") ||
            lowerName.contains("zh-hant") || lowerName.contains("繁")
        ) 25 else 0
        val gbkHintBonus = if (
            lowerName.contains(".chs.") || lowerName.contains(".sc.") ||
            lowerName.contains("gbk") || lowerName.contains("gb2312") ||
            lowerName.contains("zh-cn") || lowerName.contains("zh-hans") ||
            lowerName.contains("簡") || lowerName.contains("简")
        ) 25 else 0

        val big5Charset = firstSupportedCharset(BIG5_CHARSET_NAMES)
        val gbkCharset = firstSupportedCharset(GBK_CHARSET_NAMES)

        val big5Eval = big5Charset?.let { cs ->
            evaluateCandidate(rawBytes, cs, isTraditional = true, hintBonus = big5HintBonus)
        }
        val gbkEval = gbkCharset?.let { cs ->
            evaluateCandidate(rawBytes, cs, isTraditional = false, hintBonus = gbkHintBonus)
        }

        val winner = listOfNotNull(big5Eval, gbkEval).maxByOrNull { it.score }
            ?: return TranscodedSubtitle(rawBytes, "UTF-8", transcoded = false)

        return TranscodedSubtitle(
            bytes = winner.decoded.toByteArray(Charsets.UTF_8),
            detectedEncoding = winner.charsetName,
            transcoded = true,
        )
    }

    private data class CandidateScore(
        val charsetName: String,
        val decoded: String,
        val score: Int,
    )

    private fun evaluateCandidate(
        rawBytes: ByteArray,
        charset: Charset,
        isTraditional: Boolean,
        hintBonus: Int,
    ): CandidateScore {
        val strictOk = runCatching {
            val decoder = charset.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            decoder.decode(ByteBuffer.wrap(rawBytes)).toString()
        }.getOrNull()

        val text = strictOk ?: run {
            val decoder = charset.newDecoder()
                .onMalformedInput(CodingErrorAction.REPLACE)
                .onUnmappableCharacter(CodingErrorAction.REPLACE)
            decoder.decode(ByteBuffer.wrap(rawBytes)).toString()
        }

        var score = hintBonus + if (strictOk != null) 40 else 0
        val preferred = if (isTraditional) TRADITIONAL_PREFERRED_CHARS else SIMPLIFIED_PREFERRED_CHARS
        val exclusive = if (isTraditional) TRADITIONAL_ONLY_HINT_CHARS else SIMPLIFIED_ONLY_HINT_CHARS

        for (ch in text) {
            when {
                ch == '\uFFFD' -> score -= 100
                ch in exclusive -> score += 10
                ch in preferred -> score += 5
                ch.code in 0xE000..0xF8FF -> score -= 20 // Private Use Area
                ch.code in 0xFF61..0xFF9F -> score -= 15 // Halfwidth Katakana mojibake artifact
                ch.code < 0x20 && ch != '\n' && ch != '\r' && ch != '\t' -> score -= 20
                ch.code in 0x4E00..0x9FFF -> score += 1
            }
        }
        return CandidateScore(charsetName = charset.name(), decoded = text, score = score)
    }

    private fun isValidUtf8(bytes: ByteArray): Boolean = runCatching {
        val decoder = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        decoder.decode(ByteBuffer.wrap(bytes))
        true
    }.getOrDefault(false)

    private fun firstSupportedCharset(names: List<String>): Charset? =
        names.firstOrNull { Charset.isSupported(it) }?.let { Charset.forName(it) }
}
