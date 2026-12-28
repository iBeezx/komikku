package ibeezx.komikku.track

private const val MIN_SIMILARITY = 0.8
private const val MAX_ALTERNATIVES = 5
private const val MIN_PART_LENGTH = 6

private val HEADER = Regex(
    "^[\\s*_#>-]*(alternative (names?|titles?)|associated names?|alt(\\.|ernative)? titles?|" +
        "(nombres?|t[ií]tulos?) alternativos?|otros (nombres|t[ií]tulos))[\\s*_]*:?[\\s*_]*",
    RegexOption.IGNORE_CASE,
)
private val SEPARATOR = Regex("\\s*[;|•]\\s*|\\s+/\\s+")
private val BULLET = Regex("^\\s*([-*•+]|\\d+\\.)\\s+")

/** Names that many sources list in the description, on the header line or as a list under it. */
fun alternativeTitles(description: String?): List<String> {
    val lines = description?.lines() ?: return emptyList()
    val start = lines.indexOfFirst { HEADER.containsMatchIn(it) }
    if (start < 0) return emptyList()
    val sameLine = lines[start].replaceFirst(HEADER, "")
    val names = if (sameLine.isNotBlank()) {
        listOf(sameLine)
    } else {
        lines.drop(start + 1)
            .dropWhile { it.isBlank() }
            .takeWhile { BULLET.containsMatchIn(it) }
            .map { it.replaceFirst(BULLET, "") }
    }
    return names.flatMap { it.split(SEPARATOR) }
        // A comma may separate two names or belong to one, so the whole and its parts are both tried
        .flatMap { name ->
            val parts = name.split(", ").filter { it.length >= MIN_PART_LENGTH }
            if (parts.size > 1) listOf(name) + parts else listOf(name)
        }
        .map { it.trim(' ', '*', '_', ',') }
        .filter { it.length > 1 }
        .distinct()
        .take(MAX_ALTERNATIVES)
}

// A bracket with a number in it may tell a season or a sequel apart, so it stays
private val TAG = Regex("\\([^()\\d]*\\)|\\[[^\\[\\]\\d]*]|【[^【】\\d]*】")
private val SUFFIX = Regex("\\s*[-–|:]?\\s*\\b(sin censura|uncensored)\\s*$", RegexOption.IGNORE_CASE)
private const val MIN_CLEANED_LENGTH = 4

/** The title without the labels sources add to it, which no tracker knows. */
fun cleanTitle(title: String): String {
    val cleaned = title.replace(TAG, " ")
        .replace(SUFFIX, "")
        .replace(Regex("\\s+"), " ")
        .trim()
    return if (cleaned.length >= MIN_CLEANED_LENGTH) cleaned else title
}

/** True when two titles are the same but for case, punctuation or a few letters. */
fun sameTitle(first: String, second: String): Boolean {
    val a = first.normalized()
    val b = second.normalized()
    if (a.isEmpty() || b.isEmpty()) return false
    if (a == b) return true
    val pairsA = a.windowed(2)
    val pairsB = b.windowed(2).groupingBy { it }.eachCount().toMutableMap()
    val total = pairsA.size + b.length - 1
    if (total <= 0) return false
    val common = pairsA.count { pair ->
        val left = pairsB[pair] ?: 0
        if (left > 0) pairsB[pair] = left - 1
        left > 0
    }
    // Sequels and spin-offs often differ only by a number
    return 2.0 * common / total >= MIN_SIMILARITY && a.filter { it.isDigit() } == b.filter { it.isDigit() }
}

/** Same title but for case, accents and punctuation. The only kind that is linked without asking. */
fun exactTitle(first: String, second: String): Boolean =
    first.normalized().let { it.isNotEmpty() && it == second.normalized() }

private val ACCENTS = "áàäâéèëêíìïîóòöôúùüûñ".zip("aaaaeeeeiiiioooouuuun").toMap()

private fun String.normalized(): String =
    lowercase().map { ACCENTS[it] ?: it }.filter { it.isLetterOrDigit() }.joinToString("")
