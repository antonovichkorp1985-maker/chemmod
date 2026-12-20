package io.github.antonovichkorp.chemmod.core.telemetry

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/** One typed physical sensor reading published over [TelemetryChannel] (plan 7.2 / 7.3). */
data class TelemetryReading @JvmOverloads constructor(
    val topic: String,
    val metric: String,
    val value: Double,
    val unit: String,
    val timestampMillis: Long = System.currentTimeMillis(),
) {
    init {
        require(topic.isNotBlank()) { "Topic cannot be blank" }
        require(metric.isNotBlank()) { "Metric cannot be blank" }
        require(value.isFinite()) { "Reading value must be finite" }
    }
}

/** Handle returned by [TelemetryChannel.subscribe] to cancel a subscription cleanly. */
fun interface TelemetrySubscription {
    fun unsubscribe()
}

/** Listener receiving published telemetry readings. */
fun interface TelemetryListener {
    fun onReading(reading: TelemetryReading)
}

/**
 * Swappable transport shell for [TelemetryChannel].
 * Local wire/in-memory transport ships in core; radio transport is supplied externally
 * (e.g. Create: Radiologistics) without duplicating radio physics inside ChemMod.
 */
interface TelemetryTransport {
    val transportId: String
    fun publish(reading: TelemetryReading)
    fun subscribe(topic: String, listener: TelemetryListener): TelemetrySubscription
}

/** Default in-process synchronous transport (wired local telemetry bus). */
class LocalTelemetryTransport(override val transportId: String = "chemmod:local_wire") : TelemetryTransport {
    private val listenersByTopic = ConcurrentHashMap<String, CopyOnWriteArrayList<TelemetryListener>>()

    override fun publish(reading: TelemetryReading) {
        listenersByTopic[reading.topic]?.forEach { it.onReading(reading) }
    }

    override fun subscribe(topic: String, listener: TelemetryListener): TelemetrySubscription {
        val list = listenersByTopic.computeIfAbsent(topic) { CopyOnWriteArrayList() }
        list.add(listener)
        return TelemetrySubscription { list.remove(listener) }
    }
}

/**
 * Public publish/subscribe telemetry channel (plan 7.2).
 * Swapping the underlying [TelemetryTransport] (for instance from local cable to a
 * Create: Radiologistics radio shell) preserves the exact caller API and rebinds active listeners.
 */
class TelemetryChannel @JvmOverloads constructor(
    initialTransport: TelemetryTransport = LocalTelemetryTransport(),
) {
    @Volatile
    private var transport: TelemetryTransport = initialTransport
    private val activeSubscriptions = CopyOnWriteArrayList<BoundSubscription>()

    private class BoundSubscription(
        val topic: String,
        val listener: TelemetryListener,
        @Volatile var delegate: TelemetrySubscription,
    )

    fun transportId(): String = transport.transportId

    fun publish(topic: String, metric: String, value: Double, unit: String) {
        publish(TelemetryReading(topic, metric, value, unit))
    }

    fun publish(reading: TelemetryReading) {
        transport.publish(reading)
    }

    fun subscribe(topic: String, listener: TelemetryListener): TelemetrySubscription {
        val delegate = transport.subscribe(topic, listener)
        val bound = BoundSubscription(topic, listener, delegate)
        activeSubscriptions.add(bound)
        return TelemetrySubscription {
            bound.delegate.unsubscribe()
            activeSubscriptions.remove(bound)
        }
    }

    /**
     * Replaces the transport shell without changing the channel API or dropping subscribers.
     */
    fun switchTransport(newTransport: TelemetryTransport) {
        this.transport = newTransport
        for (bound in activeSubscriptions) {
            bound.delegate.unsubscribe()
            bound.delegate = newTransport.subscribe(bound.topic, bound.listener)
        }
    }
}
