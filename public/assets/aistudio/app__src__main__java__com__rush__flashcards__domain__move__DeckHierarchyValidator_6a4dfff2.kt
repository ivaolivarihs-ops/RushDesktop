package com.rush.flashcards.domain.move

import com.rush.flashcards.data.local.dao.MoveOperationsDao

data class DeckNode(
    val id: Long,
    val parentId: Long?
)

class DeckHierarchyValidator(
    private val moveOperationsDao: MoveOperationsDao
) {
    suspend fun getSelfAndDescendantIds(rootDeckIds: Set<Long>): Set<Long> {
        val allNodes = moveOperationsDao.getAllDeckNodes()
        val childrenMap = allNodes.groupBy { it.parentId }

        val result = HashSet<Long>(rootDeckIds)
        val queue = ArrayDeque(rootDeckIds)

        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            childrenMap[current]?.forEach { child ->
                if (result.add(child.id)) {
                    queue.addLast(child.id)
                }
            }
        }
        return result
    }
}
