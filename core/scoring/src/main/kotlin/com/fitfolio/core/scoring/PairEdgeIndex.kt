package com.fitfolio.core.scoring

import com.fitfolio.core.model.PairEdge

/**
 * Primitive open-addressed index over [PairEdge] records for O(1), zero-allocation
 * pairwise veto, affinity, and wear-count lookups in the combinatorial inner loop.
 */
internal class PairEdgeIndex private constructor(
    private val idToDense: Map<String, Int>,
    private val tableKeys: LongArray,
    private val tableSlots: IntArray,
    private val mask: Int,
    private val shift: Int,
    private val vetoedArr: BooleanArray,
    private val affinityArr: DoubleArray,
    private val wearCountArr: IntArray,
) {
    val isEmpty: Boolean
        get() = tableKeys.isEmpty()

    /** Resolves a garment [id] to its dense endpoint index, or `-1` if it has no edges. */
    fun denseIdOf(id: String): Int =
        if (isEmpty) -1 else (idToDense[id] ?: -1)

    /** Looks up the edge slot for dense IDs [idxA] and [idxB], or `-1` if absent. */
    fun findEdgeSlot(idxA: Int, idxB: Int): Int {
        if (isEmpty || idxA < 0 || idxB < 0 || idxA == idxB) return -1
        val lo: Int
        val hi: Int
        if (idxA < idxB) {
            lo = idxA
            hi = idxB
        } else {
            lo = idxB
            hi = idxA
        }
        val key = (lo.toLong() shl 20) or hi.toLong()
        var slot = (((key xor (key ushr 32)) * MIX_CONST) ushr shift).toInt() and mask
        while (true) {
            val existing = tableKeys[slot]
            if (existing == -1L) return -1
            if (existing == key) return tableSlots[slot]
            slot = (slot + 1) and mask
        }
    }

    fun isVetoed(edgeSlot: Int): Boolean =
        edgeSlot >= 0 && vetoedArr[edgeSlot]

    fun affinityAt(edgeSlot: Int): Double =
        if (edgeSlot >= 0) affinityArr[edgeSlot] else 0.0

    fun wearCountAt(edgeSlot: Int): Int =
        if (edgeSlot >= 0) wearCountArr[edgeSlot] else 0

    companion object {
        private const val MIX_CONST = -7046029254386353131L

        val EMPTY = PairEdgeIndex(
            idToDense = emptyMap(),
            tableKeys = LongArray(0),
            tableSlots = IntArray(0),
            mask = 0,
            shift = 64,
            vetoedArr = BooleanArray(0),
            affinityArr = DoubleArray(0),
            wearCountArr = IntArray(0),
        )

        fun build(edges: List<PairEdge>): PairEdgeIndex {
            if (edges.isEmpty()) return EMPTY

            val idToDense = HashMap<String, Int>(edges.size * 2)
            var nextDense = 0
            for (edge in edges) {
                if (!idToDense.containsKey(edge.itemAId)) {
                    idToDense[edge.itemAId] = nextDense++
                }
                if (!idToDense.containsKey(edge.itemBId)) {
                    idToDense[edge.itemBId] = nextDense++
                }
            }

            var capacity = 16
            val minCapacity = edges.size * 2
            while (capacity < minCapacity) {
                capacity = capacity shl 1
            }
            val mask = capacity - 1
            val shift = 64 - capacity.countTrailingZeroBits()

            val tableKeys = LongArray(capacity) { -1L }
            val tableSlots = IntArray(capacity) { -1 }
            val vetoedArr = BooleanArray(edges.size)
            val affinityArr = DoubleArray(edges.size)
            val wearCountArr = IntArray(edges.size)

            var usedEdges = 0
            for (edge in edges) {
                val idxA = idToDense.getValue(edge.itemAId)
                val idxB = idToDense.getValue(edge.itemBId)
                val lo = if (idxA < idxB) idxA else idxB
                val hi = if (idxA < idxB) idxB else idxA
                val key = (lo.toLong() shl 20) or hi.toLong()

                var slot = (((key xor (key ushr 32)) * MIX_CONST) ushr shift).toInt() and mask
                while (tableKeys[slot] != -1L && tableKeys[slot] != key) {
                    slot = (slot + 1) and mask
                }

                val edgeSlot: Int
                if (tableKeys[slot] == key) {
                    edgeSlot = tableSlots[slot]
                    vetoedArr[edgeSlot] = vetoedArr[edgeSlot] || edge.vetoed
                    affinityArr[edgeSlot] = edge.affinityScore
                    wearCountArr[edgeSlot] = maxOf(wearCountArr[edgeSlot], edge.pairWearCount)
                } else {
                    edgeSlot = usedEdges++
                    tableKeys[slot] = key
                    tableSlots[slot] = edgeSlot
                    vetoedArr[edgeSlot] = edge.vetoed
                    affinityArr[edgeSlot] = edge.affinityScore
                    wearCountArr[edgeSlot] = edge.pairWearCount
                }
            }

            return PairEdgeIndex(
                idToDense = idToDense,
                tableKeys = tableKeys,
                tableSlots = tableSlots,
                mask = mask,
                shift = shift,
                vetoedArr = vetoedArr,
                affinityArr = affinityArr,
                wearCountArr = wearCountArr,
            )
        }
    }
}
