package com.suncli.groksocial.ai
import org.junit.Assert.*
import org.junit.Test
class CloudImagePolicyTest {
 @Test fun explicitImageOnly(){
  assertFalse(CloudImagePolicy.allowed(true,false,"content","image/jpeg"))
  assertFalse(CloudImagePolicy.allowed(false,true,"content","image/jpeg"))
  assertFalse(CloudImagePolicy.allowed(true,true,"file","image/jpeg"))
  assertFalse(CloudImagePolicy.allowed(true,true,"content","audio/wav"))
  assertTrue(CloudImagePolicy.allowed(true,true,"content","image/png"))
 }
}