package com.jiim.mahmoodms.throughput.protocol

// Tokens identify session instances, not addresses reused after reconnecting.
class V3GroupMembership<S> {
    private data class Group<S>(val run: V3GroupRun, val members: Map<Any, S>)
    private var current: Group<S>? = null

    @Synchronized fun start(run: V3GroupRun, members: Map<Any, S>) {
        current?.run?.cancel()
        current = Group(run, members.toMap())
    }

    @Synchronized fun cancelFrom(token: Any): List<S> {
        val group = current ?: return emptyList()
        if (!group.members.containsKey(token)) return emptyList()
        group.run.cancel()
        // Callers act on this immutable snapshot, never on a later group's members.
        return group.members.filterKeys { it !== token }.values.toList()
    }

    @Synchronized fun cancel() { current?.run?.cancel() }
    @Synchronized fun clear() { current?.run?.cancel(); current = null }
}
