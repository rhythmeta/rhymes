package org.rhythmeta.rhymes

/** Scratch space belongs to the current recognition pass, never the shared catalog. */
fun editDistance(a: String, b: String, row: IntArray = IntArray(b.length + 1)): Int {
    if (a.isEmpty()) return b.length
    if (b.isEmpty()) return a.length
    for (j in 0..b.length) row[j] = j
    for (i in a.indices) {
        var diagonal = row[0]
        row[0] = i + 1
        for (j in b.indices) {
            val above = row[j + 1]
            row[j + 1] = if (a[i] == b[j]) diagonal else 1 + minOf(row[j], above, diagonal)
            diagonal = above
        }
    }
    return row[b.length]
}
