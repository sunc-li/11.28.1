package com.suncli.groksocial

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.suncli.groksocial.accessibility.ScreenCaptureGate
import com.suncli.groksocial.accessibility.ScreenReaderService
import com.suncli.groksocial.ai.AppDataBackup
import com.suncli.groksocial.ai.PersonalMemoryBackup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

class DataBackupActivity:ComponentActivity(){
 override fun onCreate(savedInstanceState:Bundle?){
  super.onCreate(savedInstanceState)
  ScreenCaptureGate.disable()
  stopService(android.content.Intent(this,com.suncli.groksocial.capture.ScreenOcrService::class.java))
  ScreenReaderService.requestCapture()
  setContent{DataBackupScreen(onBack={finish()})}
 }
}

@Composable private fun DataBackupScreen(onBack:()->Unit){
 val context=LocalContext.current;val scope=rememberCoroutineScope()
 var password by remember{mutableStateOf("")}
 var status by remember{mutableStateOf("请选择手机本地目录。请记住密码，无法找回。")}
 var busy by remember{mutableStateOf(false)}
 var selectedBytes by remember{mutableStateOf<ByteArray?>(null)}
 var pendingPassword by remember{mutableStateOf("")}
 var preview by remember{mutableStateOf<AppDataBackup.Preview?>(null)}
 val export=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")){uri->
  val pass=password;password=""
  if(uri!=null){busy=true;scope.launch{
    try{
     withContext(Dispatchers.IO){
      val data=AppDataBackup.export(context,pass)
      val output=context.contentResolver.openOutputStream(uri) ?: error("无法打开文件")
      output.use{it.write(data)}
     }
     status="完整本机资料加密备份已保存。保管好文件和密码。"
    }catch(error:Exception){status=error.message ?: "备份失败"}
    finally{busy=false}
  }}
 }
 val importLauncher=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->
   val pass=password;password=""
   if(uri!=null){busy=true;scope.launch{
     try{
      val data=withContext(Dispatchers.IO){
       val input=context.contentResolver.openInputStream(uri) ?: error("无法打开文件")
       input.use{stream->
        val buffer=ByteArray(8192);val out=ByteArrayOutputStream()
        while(true){val n=stream.read(buffer);if(n<0)break;require(out.size()+n<=PersonalMemoryBackup.MAX_BACKUP_BYTES){"文件过大"};out.write(buffer,0,n)}
        out.toByteArray()
       }
      }
      val result=withContext(Dispatchers.IO){AppDataBackup.preview(data,pass)}
      selectedBytes=data;pendingPassword=pass;preview=result
      status="文件已验证，请确认后恢复。"
     }catch(error:Exception){status=error.message ?: "备份或密码错误"}
     finally{busy=false}
   }}
 }
 MaterialTheme(colorScheme=darkColorScheme()){
  Scaffold{padding->Column(Modifier.fillMaxSize().padding(padding).padding(16.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)){
   OutlinedButton(onClick=onBack){Text("返回")}
   Text("完整资料备份与恢复",style=MaterialTheme.typography.headlineMedium)
   Text("加密保存个人记忆、联系人档案、阶段进度、聊天历史/复盘及学习资料。排除DeepSeek密钥、实时屏幕与麦克风权限、模型文件。只在你主动操作时导出。")
   Text("升级前建议备份；新安装后恢复。不覆盖本机已有不同资料；密码至少8字符。过大的归档需先整理再备份。")
   Text(status)
   OutlinedTextField(value=password,onValueChange={password=it.take(128)},label={Text("备份密码")},visualTransformation=PasswordVisualTransformation(),enabled=!busy&&preview==null,modifier=Modifier.fillMaxWidth())
   Button(onClick={export.launch("Grok-FullData.gsbackup")},enabled=password.length>=8&&!busy&&preview==null,modifier=Modifier.fillMaxWidth()){Text("加密备份完整资料")}
   OutlinedButton(onClick={importLauncher.launch(arrayOf("application/octet-stream","*/*"))},enabled=password.length>=8&&!busy&&preview==null,modifier=Modifier.fillMaxWidth()){Text("选择加密备份恢复")}
   preview?.let{ info->
    Text("备份包含 ${info.stores} 个模块，${info.records} 个存储项目（不是消息条数）。")
    Button(onClick={
     val data=selectedBytes;val pass=pendingPassword;preview=null;selectedBytes=null;pendingPassword=""
     if(data!=null){busy=true;scope.launch{try{
      val n=withContext(Dispatchers.IO){AppDataBackup.restore(context,data,pass)}
      status="已恢复 $n 个存储项目；请重新打开各功能页核对。"
     }catch(error:Exception){status=error.message ?: "恢复失败，未主动覆盖本机记录。"}finally{busy=false}}}
    },enabled=!busy){Text("确认恢复到本机")}
    TextButton(onClick={preview=null;selectedBytes=null;pendingPassword="";status="已取消恢复。"}){Text("取消")}
   }
  }}
 }
}
