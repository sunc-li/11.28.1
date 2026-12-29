package com.suncli.groksocial.ai
import org.junit.Assert.*
import org.junit.Test
class AppDataBackupPolicyTest {
 @Test fun neverExportSecretsOrLiveScreens(){
  assertFalse(AppDataBackupPolicy.permitted("provider_secrets"))
  assertFalse(AppDataBackupPolicy.permitted("local_screen_context"))
  assertTrue(AppDataBackupPolicy.permitted("personal_agent_memory_v1"))
  assertTrue(AppDataBackupPolicy.permitted("relationship_profile"))
 }
 @Test fun nonmatchingRecordsNeverSilentlyOverwrite(){
  assertTrue(AppDataBackupPolicy.conflict("existing","incoming"))
  assertFalse(AppDataBackupPolicy.conflict(null,"incoming"))
  assertFalse(AppDataBackupPolicy.conflict("same","same"))
 }
}
