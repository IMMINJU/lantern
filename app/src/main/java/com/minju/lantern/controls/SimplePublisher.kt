package com.minju.lantern.controls

import java.util.concurrent.Flow
import java.util.concurrent.atomic.AtomicLong

/**
 * A minimal single-subscriber [Flow.Publisher].
 *
 * The Device Controls API is the only consumer here and it subscribes once per panel, so
 * this avoids pulling in RxJava just to hand over a handful of Control objects.
 */
class SimplePublisher<T> : Flow.Publisher<T> {

    private var subscriber: Flow.Subscriber<in T>? = null
    private val requested = AtomicLong(0)
    private val pending = ArrayDeque<T>()

    @Synchronized
    override fun subscribe(subscriber: Flow.Subscriber<in T>) {
        this.subscriber = subscriber
        subscriber.onSubscribe(object : Flow.Subscription {
            override fun request(n: Long) {
                requested.addAndGet(n)
                drain()
            }

            override fun cancel() {
                close()
            }
        })
    }

    @Synchronized
    fun send(item: T) {
        pending.addLast(item)
        drain()
    }

    /** Signals that no further items are coming, which the panel needs to stop spinning. */
    @Synchronized
    fun complete() {
        subscriber?.onComplete()
        subscriber = null
        pending.clear()
    }

    @Synchronized
    private fun close() {
        subscriber = null
        pending.clear()
    }

    @Synchronized
    private fun drain() {
        val target = subscriber ?: return
        while (pending.isNotEmpty() && requested.get() > 0) {
            requested.decrementAndGet()
            target.onNext(pending.removeFirst())
        }
    }
}
