package dev.cameronpak.muser1

/**
 * Where things sit on the conversation page: the owner's bubbles on the right, Muse's on the left, the Muse
 * small in the top right corner over the text. Sizes in pixels; no Android here, so it can be tested.
 */
internal object ChatLayout {
    class Box(val side: Int, val left: Int, val top: Int)

    /** The Muse on the conversation page: a fifth of the screen's width, in the top right corner. */
    fun avatar(width: Int, margin: Int) = (width * .20f).toInt().let { Box(it, width - it - margin, margin) }

    /** The widest the owner's words may run, so their bubble never spans the screen as Muse's can. */
    fun ownMost(avail: Int) = (avail * .84f).toInt()

    /** How far the owner's words are pushed from the left so that their widest line ends at the right edge. */
    fun ownIndent(avail: Int, widest: Float) = (avail - kotlin.math.ceil(widest).toInt()).coerceAtLeast(0)

    /** One text per message Muse sent in a turn; result cards and browser entries are drawn apart. */
    fun messages(replies: Map<String, String>) =
        replies.filterKeys { !it.startsWith("card-") && !it.startsWith("browser-") }.values.filter { it.isNotBlank() }

    /** About how much of the conversation is laid out in one go, in characters; see [cost]. */
    const val CHUNK = 4000
    private const val TURN_COST = 100
    private const val PICTURE_COST = 600
    private val pictures = Regex("""\[\[r1_(?:images|photo|hotels):[^\]]*]]""")

    /** What a turn costs to draw, in characters of plain text: a turn has bubbles, and pictures have to be decoded. */
    fun cost(turn: ConversationTurn): Int = TURN_COST + cost(turn.user.orEmpty()) + turn.replies.values.sumOf { cost(it) }
    private fun cost(text: String): Int = text.length +
        (if ("[[r1_" in text) pictures.findAll(text).sumOf { m -> PICTURE_COST * (1 + m.value.count { it == '|' }) } else 0)
    fun cost(turns: List<ConversationTurn>, from: Int): Int = (from until turns.size).sumOf { cost(turns[it]) }

    /**
     * Where a run of turns that ends before [end] has to start to cost no more than [budget]. It has at least
     * [least] turns, if there are that many, whatever they cost: a turn is never divided.
     */
    fun chunkStart(turns: List<ConversationTurn>, end: Int, budget: Int = CHUNK, least: Int = 1): Int {
        var from = end; var sum = 0
        while (from > 0) {
            sum += cost(turns[from - 1])
            if (end - from >= least && sum > budget) break
            from--
        }
        return from
    }

    /** Offsets of the line breaks that make an empty line between paragraphs; those lines are drawn shorter. */
    fun paragraphGaps(text: CharSequence) = (1 until text.length).filter { text[it] == '\n' && text[it - 1] == '\n' }
}
