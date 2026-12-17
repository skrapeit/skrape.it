package it.skrape.internal.parser.text

internal fun <T : Comparable<T>> Array<out T?>.binarySearch(element: T): Int {
    var low = 0
    var high = this.size - 1

    while (low <= high) {
        val mid = (low + high).ushr(1) // safe from overflows
        val midVal = get(mid)
        val cmp = compareValues(midVal, element)

        if (cmp < 0)
            low = mid + 1
        else if (cmp > 0)
            high = mid - 1
        else
            return mid // key found
    }
    return -(low + 1)  // key not found
}
