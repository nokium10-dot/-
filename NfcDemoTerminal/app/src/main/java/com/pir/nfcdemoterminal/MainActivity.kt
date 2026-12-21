package com.pir.nfcdemoterminal

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class Phase { Idle, Connecting, Waiting, Success, Error }
private enum class ResultMode { Alternate, AlwaysSuccess, AlwaysError }

class MainActivity : ComponentActivity() {
 private var adapter:NfcAdapter?=null
 private var detected:(()->Unit)?=null
 private var tones:ToneGenerator?=null
 override fun onCreate(savedInstanceState:Bundle?) {
  super.onCreate(savedInstanceState)
  window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
  adapter=NfcAdapter.getDefaultAdapter(this)
  tones=ToneGenerator(AudioManager.STREAM_NOTIFICATION,65)
  immersive()
  setContent { TerminalDemo(this) }
 }
 private fun immersive() {
  @Suppress("DEPRECATION")
  window.decorView.systemUiVisibility=View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
 }
 fun callback(cb:()->Unit) { detected=cb }
 override fun onResume() {
  super.onResume(); immersive()
  adapter?.enableReaderMode(this,{ _:Tag -> runOnUiThread { detected?.invoke() } },
   NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or NfcAdapter.FLAG_READER_NFC_F or NfcAdapter.FLAG_READER_NFC_V or NfcAdapter.FLAG_READER_NO_PLATFORM_SOUNDS,null)
 }
 override fun onPause() { adapter?.disableReaderMode(this); super.onPause() }
 fun sound(kind:String) {
  when(kind) {
   "scan"->tones?.startTone(ToneGenerator.TONE_PROP_BEEP,90)
   "ok"->{tones?.startTone(ToneGenerator.TONE_PROP_ACK,120);window.decorView.postDelayed({tones?.startTone(ToneGenerator.TONE_PROP_ACK,120)},180)}
   else->tones?.startTone(ToneGenerator.TONE_PROP_NACK,250)
  }
 }
 override fun onDestroy(){tones?.release();super.onDestroy()}
}

@Composable private fun TerminalDemo(activity:MainActivity) {
 val prefs=remember { activity.getSharedPreferences("terminal-demo",Context.MODE_PRIVATE) }
 var amount by remember { mutableStateOf(prefs.getString("amount","1 250 ₽")?:"1 250 ₽") }
 var mode by remember { mutableStateOf(runCatching { ResultMode.valueOf(prefs.getString("mode","Alternate")!!) }.getOrDefault(ResultMode.Alternate)) }
 var wait by remember { mutableFloatStateOf(prefs.getFloat("wait",2.5f)) }
 var title by remember { mutableStateOf(prefs.getString("title","Оплата не прошла")?:"Оплата не прошла") }
 var reason by remember { mutableStateOf(prefs.getString("reason","Операция отклонена")?:"Операция отклонена") }
 var details by remember { mutableStateOf(prefs.getString("details","Попробуйте другой способ оплаты.")?:"") }
 var code by remember { mutableStateOf(prefs.getString("code","4119")?:"4119") }
 var terminal by remember { mutableStateOf(prefs.getString("terminal","20536922")?:"20536922") }
 var phase by remember { mutableStateOf(Phase.Idle) }
 var panel by remember { mutableStateOf(false) }
 var scans by remember { mutableIntStateOf(0) }
 var stamp by remember { mutableStateOf("") }
 fun start(){if(phase==Phase.Idle){scans++;phase=Phase.Connecting;activity.sound("scan")}}
 LaunchedEffect(phase) {
  if(phase==Phase.Connecting){
   delay((wait*550).toLong().coerceAtLeast(500));phase=Phase.Waiting
   delay((wait*450).toLong().coerceAtLeast(400))
   val ok=when(mode){ResultMode.AlwaysSuccess->true;ResultMode.AlwaysError->false;ResultMode.Alternate->scans%2==0}
   if(ok){phase=Phase.Success;activity.sound("ok");delay(3000);phase=Phase.Idle}
   else{stamp=SimpleDateFormat("HH:mm dd.MM.yyyy",Locale.getDefault()).format(Date());phase=Phase.Error;activity.sound("error")}
  }
 }
 DisposableEffect(Unit){activity.callback{start()};onDispose{activity.callback{}}}
 MaterialTheme(colorScheme=darkColorScheme()) {
  Box(Modifier.fillMaxSize().background(Color.Black).pointerInput(phase,panel){
   var taps=0;var previous=0L
   detectTapGestures(onTap={p->if(!panel&&phase==Phase.Idle){
    if(p.x<size.width*.22f&&p.y<size.height*.18f){val now=System.currentTimeMillis();taps=if(now-previous<650)taps+1 else 1;previous=now;if(taps>=3){panel=true;taps=0}}
    else{taps=0;start()}
   }},onDoubleTap={if(!panel&&phase==Phase.Idle)start()})
  }) {
   val glow=if(phase==Phase.Error)Color(0xFF8F2525) else Color(0xFF00D959)
   Canvas(Modifier.fillMaxSize()){val r=size.width*1.05f;drawCircle(Brush.radialGradient(listOf(glow.copy(alpha=.17f),glow.copy(alpha=.04f),Color.Transparent),Offset(size.width/2,size.height*1.03f),r),r,Offset(size.width/2,size.height*1.03f))}
   if(panel){
    SettingsPanel(amount,{amount=it},mode,{mode=it},wait,{wait=it},title,{title=it},reason,{reason=it},details,{details=it},code,{code=it},terminal,{terminal=it},
     {prefs.edit().putString("amount",amount).putString("mode",mode.name).putFloat("wait",wait).putString("title",title).putString("reason",reason).putString("details",details).putString("code",code).putString("terminal",terminal).apply();panel=false},{panel=false})
   } else {
    when(phase){
     Phase.Idle->IdleScreen(amount)
     Phase.Connecting,Phase.Waiting->ProcessingScreen(phase)
     Phase.Success->CenterScreen("Демо: успешно",amount,false)
     Phase.Error->ErrorScreen(title,reason,details,code,terminal,stamp){phase=Phase.Idle}
    }
    Text("ДЕМО • НЕ ПРИНИМАЕТ ОПЛАТУ",Modifier.align(Alignment.BottomCenter).padding(bottom=9.dp),color=Color.Gray,fontSize=9.sp,letterSpacing=1.sp)
   }
  }
 }
}

@Composable private fun IdleScreen(amount:String){
 val tr=rememberInfiniteTransition(label="smile")
 val scale by tr.animateFloat(.94f,1.06f,infiniteRepeatable(tween(1500),RepeatMode.Reverse),label="scale")
 Column(Modifier.fillMaxSize(),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center){
  Smile(Modifier.size(160.dp,100.dp),false,false)
  Spacer(Modifier.height(30.dp));Text(amount,color=Color.White,fontSize=39.sp,fontWeight=FontWeight.SemiBold)
  Spacer(Modifier.height(10.dp));Text("Приложите карту или телефон",color=Color(0xFF999999),fontSize=15.sp)
 }
}
@Composable private fun ProcessingScreen(phase:Phase){
 val tr=rememberInfiniteTransition(label="spin")
 val angle by tr.animateFloat(0f,360f,infiniteRepeatable(tween(1000,easing=LinearEasing)),label="angle")
 Column(Modifier.fillMaxSize(),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center){
  if(phase==Phase.Connecting)Smile(Modifier.size(160.dp,100.dp),false,true) else Canvas(Modifier.size(110.dp)){
   drawArc(Color(0xFF68F3A5),angle,260f,false,Offset(8.dp.toPx(),8.dp.toPx()),Size(size.width-16.dp.toPx(),size.height-16.dp.toPx()),style=androidx.compose.ui.graphics.drawscope.Stroke(7.dp.toPx(),cap=StrokeCap.Round))
  }
  Spacer(Modifier.height(34.dp));Text(if(phase==Phase.Connecting)"Подключение..." else "Жду ответа...",color=Color.White,fontSize=19.sp)
 }
}
@Composable private fun Smile(modifier:Modifier,sad:Boolean,eyes:Boolean){
 Canvas(modifier){
  if(eyes){
   drawRoundRect(Color(0xFF83F5B0),Offset(size.width*.12f,size.height*.28f),Size(size.width*.32f,size.height*.26f),androidx.compose.ui.geometry.CornerRadius(14.dp.toPx()))
   drawRoundRect(Color(0xFF83F5B0),Offset(size.width*.56f,size.height*.28f),Size(size.width*.32f,size.height*.26f),androidx.compose.ui.geometry.CornerRadius(14.dp.toPx()))
  }else{
   val path=Path().apply{if(!sad){moveTo(size.width*.12f,size.height*.38f);quadraticTo(size.width*.5f,size.height*1.03f,size.width*.88f,size.height*.38f)}else{moveTo(size.width*.12f,size.height*.75f);quadraticTo(size.width*.5f,size.height*.08f,size.width*.88f,size.height*.75f)}}
   drawPath(path,Color(0xFF78F5A5).copy(alpha=.2f),style=androidx.compose.ui.graphics.drawscope.Stroke(14.dp.toPx(),cap=StrokeCap.Round))
   drawPath(path,Color.White,style=androidx.compose.ui.graphics.drawscope.Stroke(5.dp.toPx(),cap=StrokeCap.Round))
  }
 }
}
@Composable private fun CenterScreen(title:String,sub:String,sad:Boolean){
 Column(Modifier.fillMaxSize(),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center){Smile(Modifier.size(150.dp,90.dp),sad,false);Spacer(Modifier.height(24.dp));Text(title,color=Color.White,fontSize=30.sp,fontWeight=FontWeight.Bold);Text(sub,color=Color.LightGray,fontSize=20.sp)}
}
@Composable private fun ErrorScreen(title:String,reason:String,details:String,code:String,terminal:String,time:String,close:()->Unit){
 Box(Modifier.fillMaxSize().padding(horizontal=26.dp)){
  Text("×",Modifier.align(Alignment.TopEnd).padding(top=20.dp).clickable{close()},color=Color.White,fontSize=30.sp)
  Column(Modifier.fillMaxWidth().align(Alignment.Center),horizontalAlignment=Alignment.CenterHorizontally){
   Text(title,color=Color.White,fontSize=25.sp,fontWeight=FontWeight.Bold,textAlign=TextAlign.Center)
   Spacer(Modifier.height(12.dp));Smile(Modifier.size(145.dp,72.dp),true,false);Spacer(Modifier.height(28.dp))
   Text(reason,color=Color(0xFFFF3B30),fontSize=18.sp,fontWeight=FontWeight.Bold,textAlign=TextAlign.Center)
   Spacer(Modifier.height(10.dp));Text(details,color=Color.White,fontSize=16.sp,textAlign=TextAlign.Center,lineHeight=23.sp)
  }
  Column(Modifier.align(Alignment.BottomStart).padding(bottom=34.dp)){
   Text("ошибка $code в $time",color=Color.Gray,fontSize=10.sp,fontFamily=FontFamily.Monospace)
   Text("демо-терминал: $terminal",color=Color.Gray,fontSize=10.sp,fontFamily=FontFamily.Monospace)
  }
 }
}
@Composable private fun SettingsPanel(
 amount:String,setAmount:(String)->Unit,mode:ResultMode,setMode:(ResultMode)->Unit,wait:Float,setWait:(Float)->Unit,
 title:String,setTitle:(String)->Unit,reason:String,setReason:(String)->Unit,details:String,setDetails:(String)->Unit,
 code:String,setCode:(String)->Unit,terminal:String,setTerminal:(String)->Unit,save:()->Unit,close:()->Unit
){
 Column(Modifier.fillMaxSize().background(Color(0xFF111111)).padding(18.dp),verticalArrangement=Arrangement.spacedBy(7.dp)){
  Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){Text("Настройки демо",color=Color.White,fontSize=22.sp,fontWeight=FontWeight.Bold);Text("Закрыть",color=Color(0xFF83F5B0),modifier=Modifier.clickable{close()})}
  Text("Сумма",color=Color.LightGray,fontSize=12.sp);Field(amount,setAmount,"Сумма")
  Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){listOf("100","1 500","10 000","99 990").forEach{v->Text("$v ₽",Modifier.background(Color(0xFF292929),RoundedCornerShape(7.dp)).clickable{setAmount("$v ₽")}.padding(7.dp),color=Color.White,fontSize=11.sp)}}
  Text("Режим NFC",color=Color.LightGray,fontSize=12.sp)
  listOf(ResultMode.Alternate to "Чередовать",ResultMode.AlwaysSuccess to "Всегда демо-успех",ResultMode.AlwaysError to "Всегда ошибка").forEach{(v,label)->Row(verticalAlignment=Alignment.CenterVertically){RadioButton(mode==v,{setMode(v)});Text(label,color=Color.White,fontSize=13.sp)}}
  Text("Задержка: "+wait.toString()+" сек.",color=Color.LightGray,fontSize=12.sp);Slider(wait,setWait,valueRange=1f..5f)
  Text("Текст демо-ошибки",color=Color.LightGray,fontSize=12.sp);Field(title,setTitle,"Заголовок");Field(reason,setReason,"Причина");Field(details,setDetails,"Описание")
  Row(horizontalArrangement=Arrangement.spacedBy(7.dp)){Box(Modifier.weight(1f)){Field(code,setCode,"Код")};Box(Modifier.weight(1f)){Field(terminal,setTerminal,"ID демо")}}
  Spacer(Modifier.weight(1f));Button(save,Modifier.fillMaxWidth(),colors=ButtonDefaults.buttonColors(containerColor=Color(0xFF168A50))){Text("Сохранить")}
  Text("Демонстрация: банковские операции не выполняются.",color=Color.Gray,fontSize=10.sp)
 }
}
@Composable private fun Field(value:String,change:(String)->Unit,hint:String){
 BasicTextField(value,change,Modifier.fillMaxWidth().background(Color(0xFF292929),RoundedCornerShape(7.dp)).padding(10.dp),singleLine=true,textStyle=TextStyle(color=Color.White,fontSize=14.sp),decorationBox={inner->Box{if(value.isEmpty())Text(hint,color=Color.Gray);inner()}})
}
