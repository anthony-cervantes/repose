/*
 * _=_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_=
 * Repose
 * _-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-
 * Copyright (C) 2010 - 2015 Rackspace US, Inc.
 * _-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 * =_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_-_=_
 */
package org.openrepose.nodeservice.atomfeed.impl

import jakarta.annotation.{PostConstruct, PreDestroy}
import jakarta.inject.{Inject, Named}

import org.apache.pekko.actor._
import com.typesafe.scalalogging.StrictLogging
import io.opentracing.Tracer
import org.openrepose.commons.config.manager.UpdateListener
import org.openrepose.core.filter.SystemModelInterrogator
import org.openrepose.core.services.config.ConfigurationService
import org.openrepose.core.services.httpclient.HttpClientService
import org.openrepose.core.spring.ReposeSpringProperties
import org.openrepose.core.systemmodel.config.SystemModel
import org.openrepose.docs.repose.atom_feed_service.v1.{AtomFeedConfigType, AtomFeedServiceConfigType}
import org.openrepose.nodeservice.atomfeed.impl.actors.NotifierManager._
import org.openrepose.nodeservice.atomfeed.impl.actors._
import org.openrepose.nodeservice.atomfeed.impl.auth.OpenStackIdentityV2AuthenticatedRequestFactory
import org.openrepose.nodeservice.atomfeed.{AtomFeedListener, AtomFeedService}
import org.springframework.beans.factory.annotation.Value

import scala.concurrent.duration._
import scala.jdk.CollectionConverters._

@Named
class AtomFeedServiceImpl @Inject()(@Value(ReposeSpringProperties.CORE.REPOSE_VERSION) reposeVersion: String,
                                    @Value(ReposeSpringProperties.NODE.NODE_ID) nodeId: String,
                                    httpClientService: HttpClientService,
                                    configurationService: ConfigurationService,
                                    tracer: Tracer)
  extends AtomFeedService with StrictLogging {

  import AtomFeedServiceImpl._

  // Config callbacks and listener registrations share the same lock. A manager lives
  // as long as the feed has a reader or listeners waiting for it to be configured.
  private var system = Option.empty[ActorSystem]
  private var managers = Map.empty[String, ActorRef]
  private var readers = Map.empty[String, Reader]
  private var listenerFeeds = Map.empty[String, String]
  private var isServiceEnabled = false
  private var stopped = false

  private def actorSystem: ActorSystem = system.getOrElse {
    val created = ActorSystem.create("AtomFeedServiceSystem")
    system = Some(created)
    created
  }

  @PostConstruct
  def init(): Unit = {
    logger.info("Initializing and registering configuration listeners")
    val xsdURL = getClass.getResource("/META-INF/schema/config/atom-feed-service.xsd")

    configurationService.subscribeTo(
      DefaultConfig,
      xsdURL,
      AtomFeedServiceConfigurationListener,
      classOf[AtomFeedServiceConfigType]
    )
    configurationService.subscribeTo(
      SystemModelConfig,
      SystemModelConfigurationListener,
      classOf[SystemModel]
    )
  }

  @PreDestroy
  def destroy(): Unit = {
    logger.info("Unregistering configuration listeners and shutting down service")
    configurationService.unsubscribeFrom(DefaultConfig, AtomFeedServiceConfigurationListener)
    configurationService.unsubscribeFrom(SystemModelConfig, SystemModelConfigurationListener)

    synchronized {
      stopped = true
      system.foreach(_.terminate())
      system = None
      managers = Map.empty
      readers = Map.empty
      listenerFeeds = Map.empty
    }
  }

  private def managerFor(feedId: String): ActorRef = managers.getOrElse(feedId, {
    val manager = actorSystem.actorOf(Props[NotifierManager]())
    if (isServiceEnabled) manager ! ServiceEnabled
    managers += feedId -> manager
    manager
  })

  private def releaseManagerIfUnused(feedId: String): Unit = {
    if (!readers.contains(feedId) && !listenerFeeds.valuesIterator.contains(feedId)) {
      managers(feedId) ! PoisonPill
      managers -= feedId
    }
  }

  override def registerListener(feedId: String, listener: AtomFeedListener): String = synchronized {
    if (stopped) throw new IllegalStateException("Atom feed service has stopped")
    val listenerId = java.util.UUID.randomUUID().toString
    logger.info("Attempting to register a listener with id: " + listenerId + " to feed with id: " + feedId)
    managerFor(feedId) ! AddNotifier(listenerId, listener)
    listenerFeeds += listenerId -> feedId
    listenerId
  }

  override def unregisterListener(listenerId: String): Unit = synchronized {
    logger.info("Attempting to unregister the listener with id: " + listenerId)
    listenerFeeds.get(listenerId) match {
      case Some(feedId) =>
        managers(feedId) ! RemoveNotifier(listenerId)
        listenerFeeds -= listenerId
        releaseManagerIfUnused(feedId)
      case None =>
        logger.debug("Listener not registered: " + listenerId)
    }
  }

  private def startReader(feed: AtomFeedConfigType): Unit = {
    val authentication = Option(feed.getAuthentication)
    // The schema fixes both the authentication type and its factory.
    val factory = authentication.map(new OpenStackIdentityV2AuthenticatedRequestFactory(feed, _, httpClientService))
    val timeout = authentication.map(_.getTimeout).filter(_ > 0).map(_.milliseconds).getOrElse(Duration.Inf)
    val manager = managerFor(feed.getId)
    val props = FeedReader.props(feed.getUri, httpClientService, tracer, feed.getConnectionPoolId,
      factory, timeout, manager, feed.getPollingFrequency, feed.getEntryOrder, reposeVersion)
    val reader = actorSystem.actorOf(props)
    readers += feed.getId -> Reader(feed, reader)
    // Bind here so a delayed actor startup cannot replace a newer reader on a rapid reload.
    manager ! BindFeedReader(reader)
  }

  private object AtomFeedServiceConfigurationListener extends UpdateListener[AtomFeedServiceConfigType] {
    @volatile private var initialized = false

    override def configurationUpdated(config: AtomFeedServiceConfigType): Unit = AtomFeedServiceImpl.this.synchronized {
      if (!stopped) {
        val incoming = config.getFeed.asScala.iterator.map(feed => feed.getId -> feed).toMap
        readers.foreach { case (id, reader) =>
          if (!incoming.get(id).contains(reader.config)) {
            reader.ref ! PoisonPill
            readers -= id
            releaseManagerIfUnused(id)
          }
        }
        incoming.foreach { case (id, feed) =>
          if (!readers.contains(id)) startReader(feed)
        }
        initialized = true
      }
    }

    override def isInitialized: Boolean = initialized
  }

  private object SystemModelConfigurationListener extends UpdateListener[SystemModel] {
    @volatile private var initialized = false

    override def configurationUpdated(config: SystemModel): Unit = AtomFeedServiceImpl.this.synchronized {
      if (!stopped) {
        isServiceEnabled = new SystemModelInterrogator(nodeId).getService(config, ServiceName).isPresent
        val event = if (isServiceEnabled) ServiceEnabled else ServiceDisabled
        managers.valuesIterator.foreach(_ ! event)
        initialized = true
      }
    }

    override def isInitialized: Boolean = initialized
  }
}

object AtomFeedServiceImpl {
  final val ServiceName = "atom-feed-service"

  private final val DefaultConfig = ServiceName + ".cfg.xml"
  private final val SystemModelConfig = "system-model.cfg.xml"
  private case class Reader(config: AtomFeedConfigType, ref: ActorRef)
}
