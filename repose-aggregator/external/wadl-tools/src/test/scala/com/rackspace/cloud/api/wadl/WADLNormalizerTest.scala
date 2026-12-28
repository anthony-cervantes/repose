// SPDX-License-Identifier: Apache-2.0
package com.rackspace.cloud.api.wadl

import org.junit.Assert.assertEquals
import org.junit.Test

class WADLNormalizerTest {
  @Test
  def resolvesBundledSchemaAndStylesheets(): Unit = {
    val wadl =
      <application xmlns="http://wadl.dev.java.net/2009/02">
        <resources base="http://localhost/">
          <resource path="example"><method name="GET" id="getExample"/></resource>
        </resources>
      </application>

    val normalizer = new WADLNormalizer
    val result = normalizer.normalize(wadl)
    assertEquals("GET", (result \\ "method" \ "@name").text)
  }
}
