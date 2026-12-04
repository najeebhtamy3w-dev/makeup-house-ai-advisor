package com.makeuphouse.visualfinderlite

import com.makeuphouse.visualfinderlite.lens.GoogleImageChoice
import org.junit.Assert.*
import org.junit.Test

class GoogleImageChoiceTest {
 @Test fun prefersOriginalEncodedInGoogleResultOverThumbnail(){
  val thumb="https://encrypted-tbn0.gstatic.com/images?q=tbn:x"
  val full="https://brand.example/product+cream.jpg?size=2000&color=white"
  val link="https://www.google.com/imgres?imgurl="+java.net.URLEncoder.encode(full,"UTF-8")+"&imgrefurl=https%3A%2F%2Fbrand.example%2Fproduct"
  assertEquals(full,GoogleImageChoice.original(listOf(thumb,link)))
  assertNull(GoogleImageChoice.original(listOf(thumb,"https://brand.example/product")))
 }
 @Test fun neverTreatsAnUntrustedLinkAsAGoogleImageRedirect(){
  assertNull(GoogleImageChoice.original(listOf("","https://google.com.attacker.test/imgres?imgurl=https://brand.example/a.jpg")))
  assertNull(GoogleImageChoice.original(listOf("","https://www.google.com/imgres?imgurl=file:///private")))
  assertEquals("https://brand.example/full.jpg",GoogleImageChoice.original(listOf("https://brand.example/full.jpg")))
 }
}
