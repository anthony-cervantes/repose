package com.rackspace.com.papi.components.checker.util

import com.codahale.metrics.{Gauge, MetricRegistry}
import com.codahale.metrics.jmx.JmxReporter
import org.apache.commons.pool.ObjectPool

object Instrumented {
  val metricRegistry = new MetricRegistry()
  val metricDomain = "com.rackspace.com.papi.components.checker"
  val reporter = JmxReporter
    .forRegistry(metricRegistry)
    .inDomain(metricDomain)
    .createsObjectNamesWith(new JmxObjectNameFactory())
    .build()
  reporter.start()
}

import Instrumented._

/**
  * @see nl.grons.metrics.scala.InstrumentedBuilder
  */
trait Instrumented {

  def getRegistryClassName(clazz: Class[_]): String = {
    clazz.getName
      .replace(metricDomain,"")
      // @see nl.grons.metrics.scala.MetricName
      .replace("$$anonfun", ".")
      .replace("$apply", ".")
      .replaceAll("""\$\d*""", ".")
      .replace(".package.", ".")
      .replaceAll("""^\.""", "")
      .replaceAll("""\.$""", "")
  }

  protected def registerPoolMetrics(pool: ObjectPool[?], key: String = ""): Unit = {
    val name = getRegistryClassName(getClass)
    gaugeOrAdd(MetricRegistry.name(name, "Active", key))(pool.getNumActive)
    gaugeOrAdd(MetricRegistry.name(name, "Idle", key))(pool.getNumIdle)
  }

  def gaugeOrAdd[T](name: String)(value: => T): Gauge[T] =
    gaugeOrAdd(name, new Gauge[T] {
      override def getValue: T = value
    })

  def gaugeOrAdd[T](name: String, gauge: Gauge[T]): Gauge[T] =
    metricRegistry.gauge[Gauge[T]](name, () => gauge)
}
