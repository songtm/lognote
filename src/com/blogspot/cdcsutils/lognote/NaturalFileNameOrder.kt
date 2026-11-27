package com.blogspot.cdcsutils.lognote

internal object NaturalFileNameOrder : Comparator<String> {
    override fun compare(left: String, right: String): Int {
        var i = 0
        var j = 0
        while (i < left.length && j < right.length) {
            if (left[i] in '0'..'9' && right[j] in '0'..'9') {
                val leftStart = i
                val rightStart = j
                while (i < left.length && left[i] in '0'..'9') i++
                while (j < right.length && right[j] in '0'..'9') j++

                // Compare significant digits as text so long numbers cannot overflow.
                val a = left.substring(leftStart, i).trimStart('0')
                val b = right.substring(rightStart, j).trimStart('0')
                if (a.length != b.length) return a.length.compareTo(b.length)
                val digits = a.compareTo(b)
                if (digits != 0) return digits
                val width = (i - leftStart).compareTo(j - rightStart)
                if (width != 0) return width
            } else {
                val result = left[i].lowercaseChar().compareTo(right[j].lowercaseChar())
                if (result != 0) return result
                i++
                j++
            }
        }
        return (left.length - i).compareTo(right.length - j)
    }
}
