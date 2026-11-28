package de.mineking.hexo.utils.coroutines

import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class MergeOrderedTest {
    private data class Entry(val rank: Int, val source: String) : Comparable<Entry> {
        override fun compareTo(other: Entry): Int = rank.compareTo(other.rank)
    }

    @Test
    fun `interleaves naturally ordered sources and prefers left on ties`() = runTest {
        val first = listOf(Entry(1, "left"), Entry(3, "left"), Entry(5, "left"))
        val second = listOf(Entry(2, "right"), Entry(3, "right"), Entry(4, "right"))
        assertEquals(
            listOf(first[0], second[0], first[1], second[1], second[2], first[2]),
            first.asFlow().mergeOrdered(second.asFlow()).toList(),
        )
    }

    @Test
    fun `supports empty sources and early termination`() = runTest {
        val entries = listOf(1, 2, 3)
        assertEquals(entries, emptyFlow<Int>().mergeOrdered(entries.asFlow()).toList())
        assertEquals(entries, entries.asFlow().mergeOrdered(emptyFlow()).toList())
        assertEquals(emptyList(), emptyFlow<Int>().mergeOrdered(emptyFlow()).toList())
        assertEquals(0, entries.asFlow().mergeOrdered(listOf(0).asFlow()).first())
    }
}
