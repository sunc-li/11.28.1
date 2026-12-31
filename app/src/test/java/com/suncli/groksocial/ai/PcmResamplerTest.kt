package com.suncli.groksocial.ai
import org.junit.Assert.*
import org.junit.Test
class PcmResamplerTest {
 @Test fun downmixAndSameRate() {
  assertArrayEquals(shortArrayOf(0,1000), PcmResampler(16000,2).convert(shortArrayOf(100,-100,1200,800)))
 }
 @Test fun streamingMatchesWholeInput() {
  val samples=ShortArray(420) { (it*10).toShort() }
  val whole=PcmResampler(44100,1).convert(samples)
  val rs=PcmResampler(44100,1)
  val pieces=rs.convert(samples.copyOfRange(0,200))+rs.convert(samples.copyOfRange(200,420))
  assertArrayEquals(whole,pieces)
 }
}
