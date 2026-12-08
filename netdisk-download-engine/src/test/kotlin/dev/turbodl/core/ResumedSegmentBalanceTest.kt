package dev.turbodl.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ResumedSegmentBalanceTest {
    @Test
    fun splitsAnOlderGridToSupplyThirtyTwoWorkersWithoutChangingDownloadedBytes() {
        val total = 40 * MIB
        val completed = SegmentStore.Piece(0, 4 * MIB - 1, 4 * MIB)
        val partial = SegmentStore.Piece(4 * MIB, total - 1, 4 * MIB)
        val oldGrid = listOf(completed, partial)

        val balanced = SegmentScheduler.rebalanceResumedPieces(oldGrid, 32, MIB, 512)

        assertEquals(32, balanced.count { !it.complete })
        assertEquals(8 * MIB, balanced.sumOf { it.written })
        assertEquals(4 * MIB - 1, balanced.first().end)
        assertEquals(4 * MIB, balanced.first().written)
        assertEquals(8 * MIB, balanced[1].start + balanced[1].written)
        assertTrue(balanced.filterNot { it.complete }.all { it.length - it.written >= MIB })
        assertEquals(total - 1, balanced.last().end)
        balanced.zipWithNext().forEach { (previous, next) ->
            assertEquals(previous.end + 1, next.start)
        }
        assertEquals(total - 1, partial.end)
        assertEquals(4 * MIB, partial.written)
    }

    @Test
    fun honoursTheGridLimitAndDoesNotResplitAResumeWithInsufficientWork() {
        val completed = SegmentStore.Piece(0, MIB - 1, MIB)
        val older = listOf(completed, SegmentStore.Piece(MIB, 9 * MIB - 1))
        val limited = SegmentScheduler.rebalanceResumedPieces(older, 32, MIB, 3)
        assertEquals(3, limited.size)

        val shortTail = listOf(completed, SegmentStore.Piece(MIB, 2 * MIB - 1, MIB / 2))
        assertSame(shortTail, SegmentScheduler.rebalanceResumedPieces(shortTail, 32, MIB, 512))
        assertSame(older, SegmentScheduler.rebalanceResumedPieces(older, 32, MIB, 2))
    }

    @Test
    fun aFullLegacyGridReleasesSlotsByCombiningOnlyCompletedIntervals() {
        val pieceSize = 16 * MIB
        val partialIndices = setOf(140, 145, 146, 500)
        val oldGrid = List(512) { index ->
            SegmentStore.Piece(index * pieceSize, (index + 1) * pieceSize - 1,
                if (index in partialIndices) MIB else pieceSize)
        }

        val balanced = SegmentScheduler.rebalanceResumedPieces(oldGrid, 32, MIB, 512)

        assertEquals(32, balanced.count { !it.complete })
        assertTrue(balanced.size <= 512)
        assertEquals(512 * pieceSize - 1, balanced.last().end)
        balanced.zipWithNext().forEach { (previous, next) -> assertEquals(previous.end + 1, next.start) }
        assertEquals(writtenRuns(oldGrid), writtenRuns(balanced))
        assertEquals(512, oldGrid.size)
        oldGrid.forEachIndexed { index, piece ->
            assertEquals((index + 1) * pieceSize - 1, piece.end)
            assertEquals(if (index in partialIndices) MIB else pieceSize, piece.written)
        }
    }

    @Test
    fun doesNotRebuildFreshGridsOrGridsAlreadyCoveringTheActiveLimit() {
        val fresh = listOf(SegmentStore.Piece(0, 8 * MIB - 1))
        assertSame(fresh, SegmentScheduler.rebalanceResumedPieces(fresh, 32, MIB, 512))

        val alreadyEnough = listOf(SegmentStore.Piece(0, 4 * MIB - 1, MIB),
            SegmentStore.Piece(4 * MIB, 8 * MIB - 1))
        assertSame(alreadyEnough, SegmentScheduler.rebalanceResumedPieces(alreadyEnough, 2, MIB, 512))
    }

    private fun writtenRuns(pieces: List<SegmentStore.Piece>): List<LongRange> {
        val runs = mutableListOf<LongRange>()
        for (piece in pieces) {
            if (piece.written == 0L) continue
            val end = piece.start + piece.written - 1
            val previous = runs.lastOrNull()
            if (previous != null && previous.last + 1 == piece.start) {
                runs[runs.lastIndex] = previous.first..end
            } else {
                runs.add(piece.start..end)
            }
        }
        return runs
    }

    private companion object {
        const val MIB = 1024L * 1024
    }
}
