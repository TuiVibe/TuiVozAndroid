/** In-memory public catalogs (nodes, smilies, reactions). API JSON is never stored on disk. */
package app.tuivoz.data

import app.tuivoz.core.NodeCatalog
import app.tuivoz.core.Reaction
import app.tuivoz.core.Smilie
import kotlinx.coroutines.sync.withLock

class CatalogRepository(private val api: TuiVozApi) {
    @Volatile private var nodesMemory: NodeCatalog? = null
    @Volatile private var smiliesMemory: List<Smilie>? = null
    @Volatile private var reactionsMemory: List<Reaction>? = null
    private val nodesLock = kotlinx.coroutines.sync.Mutex()
    private val smiliesLock = kotlinx.coroutines.sync.Mutex()
    private val reactionsLock = kotlinx.coroutines.sync.Mutex()
    private val stateLock = Any()
    private var generation = 0L

    private fun currentGeneration(): Long = synchronized(stateLock) { generation }

    private inline fun storeIfCurrent(gen: Long, store: () -> Unit) {
        synchronized(stateLock) {
            if (generation == gen) store()
        }
    }

    suspend fun nodes(force: Boolean = false): NodeCatalog {
        if (!force) nodesMemory?.let { return it }
        return nodesLock.withLock {
            if (!force) nodesMemory?.let { return@withLock it }
            val gen = currentGeneration()
            val fresh = api.nodes()
            val parsed = NodeCatalog.from(fresh)
            storeIfCurrent(gen) { nodesMemory = parsed }
            parsed
        }
    }

    suspend fun smilies(force: Boolean = false): List<Smilie> {
        if (!force) smiliesMemory?.let { return it }
        return smiliesLock.withLock {
            if (!force) smiliesMemory?.let { return@withLock it }
            val gen = currentGeneration()
            val fresh = api.smilies()
            val parsed = Smilie.list(fresh)
            storeIfCurrent(gen) { smiliesMemory = parsed }
            parsed
        }
    }

    suspend fun reactions(force: Boolean = false): List<Reaction> {
        if (!force) reactionsMemory?.let { return it }
        return reactionsLock.withLock {
            if (!force) reactionsMemory?.let { return@withLock it }
            val gen = currentGeneration()
            val fresh = api.reactions()
            val parsed = Reaction.list(fresh)
            storeIfCurrent(gen) { reactionsMemory = parsed }
            parsed
        }
    }

    fun invalidate() {
        synchronized(stateLock) {
            generation += 1
            nodesMemory = null
            smiliesMemory = null
            reactionsMemory = null
        }
        app.tuivoz.bbcode.SmilieHtml.reset()
        app.tuivoz.ui.components.SmilieCache.reset()
    }
}

