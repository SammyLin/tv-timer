package ai.threemi.tvtimer

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.delay
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/**
 * 介面規則(taste-skill 的 true-black-flat):
 *  - 暖黑底、卡片只靠亮度分層,沒有漸層、陰影、外框、emoji
 *  - 唯一的顏色是「燈光琥珀」,只用在時間數字上(剩幾分、今天還能看多少),不上按鈕
 *  - 主要按鈕用反白(白底黑字的膠囊);選到的選項也是反白
 *  - 遙控器焦點:放大一點、表面變亮、白色外圈,三公尺外看得到
 *  - 每個小孩有固定的字首圓圈和自己的淡色
 * 字級是網頁規格放大約 1.5 倍,給沙發距離看的電視用。
 */
object T {
  // 顏色跟著爸媽選的配色(Theme.current)走,換配色時畫面會自己重畫
  private val p get() = Theme.current
  val Ground get() = p.ground
  val Surface get() = p.surface
  val Raised get() = p.raised
  val Lit get() = p.lit
  val Text get() = p.text
  val Muted get() = p.muted
  val Faint get() = p.faint
  /** 時間數字的強調色(暖黑配色是琥珀色,名字沿用) */
  val Amber get() = p.accent
  val Ink get() = p.ink
  /** 反白(選到)時進度條的底 */
  val InvertedTrack get() = if (p.light) Color(0xFF55524E) else Color(0xFFDDDDDD)
  val Card = RoundedCornerShape(20.dp)
  val Pill = RoundedCornerShape(999.dp)

  /** 每個小孩一個色相,彼此差 60 度以上;避開紫色。亮色配色用淺底深字 */
  private val hues = floatArrayOf(200f, 340f, 150f, 30f, 100f, 250f)
  fun kidBg(i: Int) = if (p.light) Color.hsl(hues[i % hues.size], 0.6f, 0.86f) else Color.hsl(hues[i % hues.size], 0.35f, 0.24f)
  fun kidInk(i: Int) = if (p.light) Color.hsl(hues[i % hues.size], 0.55f, 0.3f) else Color.hsl(hues[i % hues.size], 0.75f, 0.82f)
}

/** 電視四周留安全邊(有些電視會裁掉邊緣) */
private val Edge = 56.dp

@Composable
fun LockScreen() {
  val s by Store.state.collectAsState()
  Box(Modifier.fillMaxSize().background(T.Ground).padding(horizontal = Edge, vertical = 28.dp)) {
    when {
      s.nightUntil != null -> NightLock(s.nightUntil!!)
      s.timeUp -> TimeUp(s)
      s.pendingApproval != null -> Approval(s.pendingApproval!!)
      else -> Picker(s)
    }
  }
}

// ---------------- 選誰、選多久 ----------------

private const val CUSTOM = -1

@Composable
private fun Picker(s: State) {
  val cfg = s.config
  // 爸媽把其中一個小孩設成不能看了,就不給「繼續上次」
  val paused = s.session?.takeIf { p -> !p.running && !p.unlimited && p.remainingMs > 0 && p.kids.none { cfg.limitFor(it) == 0 } }
  var kids by remember { mutableStateOf(listOf<String>()) }
  var unlimited by remember { mutableStateOf(false) }
  var minutes by rememberSaveable { mutableIntStateOf(cfg.presets.firstOrNull() ?: 30) }
  var custom by rememberSaveable { mutableIntStateOf(cfg.customMinutes) }
  var editingCustom by remember { mutableStateOf(false) }
  val first = remember { FocusRequester() }
  LaunchedEffect(editingCustom) { if (!editingCustom) runCatching { first.requestFocus() } }

  fun leftToday(kid: String): Long? =
    cfg.limitFor(kid)?.let { (it * 60_000L - (s.watchedToday[kid] ?: 0)).coerceAtLeast(0) }

  if (editingCustom) {
    CustomMinutes(custom) { custom = it; minutes = CUSTOM; editingCustom = false }
    return
  }

  val ready = unlimited || kids.isNotEmpty()
  fun start() = when {
    unlimited -> { Store.requestApproval(); Unit }
    kids.isEmpty() -> Unit
    else -> {
      val want = if (minutes == CUSTOM) custom else minutes
      // 有每日上限時,最多看到其中一個人用完為止
      val cap = kids.mapNotNull { leftToday(it) }.minOrNull()?.let { mins(it) }
      Store.start(kids, if (cap != null) minOf(want, cap) else want)
    }
  }

  Column(Modifier.fillMaxSize()) {
    TopBar()
    Spacer(Modifier.weight(0.5f))
    Text("誰要看電視?", style = H1)
    // 有「繼續上次」時畫面比較擠,說明那行就收起來
    if (paused == null) {
      Spacer(Modifier.height(6.dp))
      Text(
        "最多選兩個人" + if (cfg.dailyLimit > 0) ",每人每天 ${cfg.dailyLimit} 分" else "",
        style = Body.copy(color = T.Muted),
      )
    }
    Spacer(Modifier.height(18.dp))

    if (paused != null) {
      Focusable(
        Modifier.fillMaxWidth().height(76.dp).focusRequester(first),
        shape = T.Card,
        onClick = { Store.resume() },
      ) { _ ->
        Row(Modifier.fillMaxSize().padding(horizontal = 28.dp), verticalAlignment = Alignment.CenterVertically) {
          Column(Modifier.weight(1f)) {
            Text("繼續上次", style = Small.copy(color = T.Muted))
            Text(paused.kids.joinToString("、"), style = Name)
          }
          Minutes(mins(paused.remainingMs), 40.sp, label = "還剩")
        }
      }
      Spacer(Modifier.height(14.dp))
    }

    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
      cfg.kids.forEachIndexed { i, kid ->
        val left = leftToday(kid)
        val done = left == 0L
        KidCard(
          Modifier.weight(1f).let { if (i == 0 && paused == null) it.focusRequester(first) else it },
          index = i,
          name = kid,
          selected = kid in kids,
          disabled = done,
          pausedLeft = paused?.takeIf { kid in it.kids }?.let { mins(it.remainingMs) },
          watched = watchedMins(s.watchedToday[kid] ?: 0),
          left = left?.let { mins(it) },
          limit = cfg.limitFor(kid) ?: 0,
          blockedUntil = cfg.kidLimits[kid]?.takeIf { it.minutes == 0 && cfg.limitFor(kid) == 0 }?.let { it.until ?: "" },
        ) {
          if (!done) {
            unlimited = false
            kids = if (kid in kids) kids - kid else (kids + kid).takeLast(2)
          }
        }
      }
      Focusable(
        Modifier.weight(1f).height(116.dp),
        shape = T.Card,
        selected = unlimited,
        onClick = { unlimited = !unlimited; if (unlimited) kids = emptyList() },
      ) { inverted ->
        Column(Modifier.fillMaxSize().padding(22.dp), verticalArrangement = Arrangement.Center) {
          Text("不限制", style = Name.copy(color = if (inverted) T.Ink else T.Text))
          Text("要爸媽同意", style = Small.copy(color = if (inverted) T.Raised else T.Muted))
        }
      }
    }

    Spacer(Modifier.weight(1f).heightIn(min = 18.dp))
    Text("看多久", style = Body.copy(color = T.Muted))
    Spacer(Modifier.height(8.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
      cfg.presets.forEach { p ->
        Choice("$p 分", selected = !unlimited && minutes == p, disabled = unlimited) { minutes = p }
      }
      Choice("自訂 $custom 分", selected = !unlimited && minutes == CUSTOM, disabled = unlimited) { editingCustom = true }
      Spacer(Modifier.weight(1f))
      Primary(if (unlimited) "請爸媽同意" else "開始", enabled = ready, width = 210.dp) { start() }
    }
    // 剛裝好時主畫面會被這個鎖定畫面蓋住,所以手機網址和初始密碼也放這裡;爸媽改掉密碼後就不顯示
    if (!Store.isSetupShown) {
      Spacer(Modifier.height(14.dp))
      Text(
        "爸媽手機打開 http://${Net.localIp() ?: "電視IP"}:${BuildConfig.PARENT_PORT}/  ·  爸媽密碼 ${cfg.pin}(在手機改掉後就不顯示)",
        style = Small.copy(color = T.Faint),
      )
    }
    Spacer(Modifier.weight(0.5f))
  }
}

@Composable
private fun KidCard(
  modifier: Modifier,
  index: Int,
  name: String,
  selected: Boolean,
  disabled: Boolean,
  pausedLeft: Int?,
  watched: Int,
  left: Int?,
  limit: Int,
  /** 爸媽設成不能看:"" = 沒期限,不然是到哪天(yyyy-MM-dd) */
  blockedUntil: String? = null,
  onClick: () -> Unit,
) {
  Focusable(modifier.height(116.dp), shape = T.Card, selected = selected, disabled = disabled, onClick = onClick) { inverted ->
    Column(Modifier.fillMaxSize().padding(horizontal = 22.dp, vertical = 16.dp), verticalArrangement = Arrangement.SpaceBetween) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(44.dp).clip(CircleShape).background(T.kidBg(index)), contentAlignment = Alignment.Center) {
          Text(initial(name), style = TextStyle(color = T.kidInk(index), fontSize = 22.sp, fontWeight = FontWeight.SemiBold))
        }
        Spacer(Modifier.width(14.dp))
        Text(name, style = Name.copy(color = if (inverted) T.Ink else T.Text), maxLines = 1)
      }
      val sub = if (inverted) T.Raised else T.Muted
      when {
        blockedUntil != null -> Text(
          if (blockedUntil.isEmpty()) "爸媽設定暫停看電視"
          else "暫停到 ${blockedUntil.substring(5).replace("-", "/").trimStart('0').replace("/0", "/")}",
          style = Small.copy(color = sub),
        )
        pausedLeft != null -> Row(verticalAlignment = Alignment.Bottom) {
          Text("上次還剩 ", style = Small.copy(color = sub))
          Text("$pausedLeft 分", style = Small.copy(color = if (inverted) T.Ink else T.Amber, fontWeight = FontWeight.SemiBold))
        }
        left != null -> Column {
          Row(verticalAlignment = Alignment.Bottom) {
            Text(if (left == 0) "今天看完了" else "今天還能看 ", style = Small.copy(color = sub))
            if (left > 0) Text("$left 分", style = Small.copy(color = if (inverted) T.Ink else T.Amber, fontWeight = FontWeight.SemiBold))
          }
          Spacer(Modifier.height(8.dp))
          Allowance(if (limit > 0) left.toFloat() / limit else 0f, inverted)
        }
        else -> Text("今天看了 $watched 分", style = Small.copy(color = sub))
      }
    }
  }
}

/** 今天剩下的額度:琥珀色是還能看的部分 */
@Composable
private fun Allowance(fraction: Float, inverted: Boolean) {
  Box(Modifier.fillMaxWidth().height(6.dp).clip(T.Pill).background(if (inverted) T.InvertedTrack else T.Raised)) {
    Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).fillMaxHeight().clip(T.Pill).background(if (inverted) T.Ink else T.Amber))
  }
}

@Composable
private fun TopBar() {
  var now by remember { mutableStateOf(LocalTime.now()) }
  LaunchedEffect(Unit) { while (true) { now = LocalTime.now(); delay(15_000) } }
  Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    Mark()
    Spacer(Modifier.width(12.dp))
    Text("看電視計時", style = Small.copy(color = T.Muted))
    Spacer(Modifier.weight(1f))
    Text(now.format(DateTimeFormatter.ofPattern("HH:mm")), style = Small.copy(color = T.Muted))
  }
}

/** App 的記號:一個時鐘面,指針停在快一小時的地方 */
@Composable
private fun Mark() {
  // App 圖示(吉祥物小電)
  Image(painterResource(R.drawable.icon), null, Modifier.size(34.dp).clip(RoundedCornerShape(9.dp)))
}

// ---------------- 時間到 ----------------

@Composable
private fun TimeUp(s: State) {
  val first = remember { FocusRequester() }
  LaunchedEffect(Unit) { first.requestFocus() }
  val names = s.config.kids.filter { (s.watchedToday[it] ?: 0) >= 60_000 }
  Column(Modifier.fillMaxSize()) {
    TopBar()
    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) {
    Text("時間到了", style = H1.copy(fontSize = 64.sp))
    Spacer(Modifier.height(14.dp))
    if (names.isNotEmpty()) {
      Row(verticalAlignment = Alignment.Bottom) {
        names.forEachIndexed { i, k ->
          Text((if (i > 0) ",$k" else k) + "今天看了 ", style = Lead.copy(color = T.Muted))
          Text("${watchedMins(s.watchedToday[k] ?: 0)} 分", style = Lead.copy(color = T.Amber, fontWeight = FontWeight.SemiBold))
        }
      }
    }
    Text("站起來走走,讓眼睛看看窗外。", style = Lead.copy(color = T.Muted))
    Spacer(Modifier.height(36.dp))
    Primary("知道了", enabled = true, width = 240.dp, modifier = Modifier.focusRequester(first)) { Store.dismissTimeUp() }
    }
    // 小電抱著響個不停的鬧鐘
    Image(painterResource(R.drawable.tvbot_alarm), null, Modifier.size(320.dp))
    }
  }
}

// ---------------- 定時鎖定(爸媽在手機設的幾點鎖定) ----------------

@Composable
private fun NightLock(until: Long) {
  val back = remember(until) {
    java.time.Instant.ofEpochMilli(until).atZone(java.time.ZoneId.systemDefault()).toLocalTime().format(DateTimeFormatter.ofPattern("H:mm"))
  }
  var typing by remember { mutableStateOf(false) }
  if (typing) {
    PinPad("爸媽解除鎖定", onCancel = { typing = false }) { Store.unlockNight() }
    return
  }
  val first = remember { FocusRequester() }
  LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
  Column(Modifier.fillMaxSize()) {
    TopBar()
    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
      Column(Modifier.weight(1f)) {
        Text("今天的電視時間結束了", style = H1, maxLines = 1)
        Spacer(Modifier.height(14.dp))
        Text("明天早上 $back 再來看哦。", style = Lead.copy(color = T.Muted))
        Spacer(Modifier.height(10.dp))
        Text("要提早看,請爸媽用手機或輸入密碼解除", style = Body.copy(color = T.Faint))
        Spacer(Modifier.height(28.dp))
        Secondary("爸媽輸入密碼", Modifier.focusRequester(first)) { typing = true }
      }
      Image(painterResource(R.drawable.tvbot_wave), null, Modifier.size(300.dp))
    }
  }
}

// ---------------- 等爸媽同意 ----------------

@Composable
private fun Approval(code: String) {
  var typing by remember { mutableStateOf(false) }
  if (typing) {
    PinPad("不限制,爸媽輸入密碼", onCancel = { typing = false }) { Store.startUnlimited(emptyList()) }
    return
  }
  val first = remember { FocusRequester() }
  LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
  val url = remember(code) { "http://${Net.localIp() ?: "電視IP"}:${BuildConfig.PARENT_PORT}/?code=$code" }
  val qr = remember(url) { qrBitmap(url, 480) }
  Column(Modifier.fillMaxSize()) {
    TopBar()
    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
      Column(Modifier.weight(1f)) {
        Text("不限制,要爸媽同意", style = H1)
        Spacer(Modifier.height(16.dp))
        Text("用手機相機掃右邊的 QR code,", style = Lead)
        Text("輸入爸媽密碼就會開始。", style = Lead)
        Spacer(Modifier.height(10.dp))
        Text("手機要連家裡的 Wi-Fi;也可以用遙控器輸入密碼", style = Body.copy(color = T.Faint))
        Spacer(Modifier.height(36.dp))
        // 小電放在按鈕旁邊,不要擠到文字(電視只有 960dp 寬)
        Row(verticalAlignment = Alignment.CenterVertically) {
          Secondary("取消", Modifier.focusRequester(first)) { Store.cancelApproval() }
          Spacer(Modifier.width(14.dp))
          Secondary("輸入密碼") { typing = true }
          Spacer(Modifier.width(20.dp))
          Image(painterResource(R.drawable.tvbot_phone), null, Modifier.size(110.dp))
        }
      }
      Spacer(Modifier.width(24.dp))
      Image(qr.asImageBitmap(), "爸媽同意用的 QR code", Modifier.size(340.dp).clip(T.Card).background(Color.White).padding(18.dp))
    }
  }
}

// ---------------- 遙控器輸入爸媽密碼 ----------------

/**
 * 上面一個密碼輸入框:按 OK 叫出電視鍵盤,遙控器的數字鍵、Google TV 手機遙控器的鍵盤都能直接打。
 * 右邊的數字盤留著給只有方向鍵的遙控器用,兩邊打的是同一個密碼。
 * 小孩常常坐旁邊,所以只顯示圓點。密碼對了就 onOk;錯誤次數跟手機頁共用(Pin)。
 */
@Composable
private fun PinPad(title: String, onCancel: () -> Unit, onOk: () -> Unit) {
  var typed by remember { mutableStateOf("") }
  var error by remember { mutableStateOf<String?>(null) }
  var fieldFocused by remember { mutableStateOf(false) }
  val field = remember { FocusRequester() }
  val keyboard = LocalSoftwareKeyboardController.current
  val focus = LocalFocusManager.current
  // 一進來就把焦點放在輸入框、叫出鍵盤:要用數字盤的人按 BACK 收起鍵盤、往右走就好
  LaunchedEffect(Unit) { runCatching { field.requestFocus(); keyboard?.show() } }

  fun set(v: String) { typed = v.filter { it.isDigit() }.take(8); error = null }
  fun submit() {
    if (typed.isEmpty()) return
    val err = Pin.check(typed)
    typed = ""
    if (err == null) { keyboard?.hide(); onOk() } else error = err
  }

  Column(
    Modifier.fillMaxSize().onPreviewKeyEvent { e ->
      if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
      val code = e.nativeKeyEvent.keyCode
      when (code) {
        // 輸入框有焦點時讓它自己處理數字鍵,不然會打兩次
        in android.view.KeyEvent.KEYCODE_0..android.view.KeyEvent.KEYCODE_9 ->
          if (fieldFocused) false else { set(typed + ('0' + (code - android.view.KeyEvent.KEYCODE_0))); true }
        android.view.KeyEvent.KEYCODE_DEL -> if (fieldFocused) false else { set(typed.dropLast(1)); true }
        android.view.KeyEvent.KEYCODE_BACK -> { onCancel(); true }
        else -> false
      }
    },
  ) {
    TopBar()
    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
      Column(Modifier.weight(1f)) {
        Text(title, style = H1, maxLines = 1)
        Spacer(Modifier.height(24.dp))
        PinField(
          typed, ::set,
          Modifier.focusRequester(field)
            .onFocusChanged { fieldFocused = it.isFocused }
            .onPreviewKeyEvent { e ->
              if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
              when (e.nativeKeyEvent.keyCode) {
                // OK 鍵:沒鍵盤就叫出來,已經有字就送出
                android.view.KeyEvent.KEYCODE_DPAD_CENTER -> { if (typed.isEmpty()) keyboard?.show() else submit(); true }
                // 輸入框會把左右吃掉拿來移游標,這裡改成換焦點
                android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> { keyboard?.hide(); focus.moveFocus(FocusDirection.Right); true }
                android.view.KeyEvent.KEYCODE_DPAD_DOWN -> { keyboard?.hide(); focus.moveFocus(FocusDirection.Down); true }
                else -> false
              }
            },
          focused = fieldFocused,
          onDone = ::submit,
        )
        Spacer(Modifier.height(14.dp))
        Text(error ?: " ", style = Body.copy(color = T.Amber))
        Spacer(Modifier.height(28.dp))
        Secondary("取消") { onCancel() }
      }
      Spacer(Modifier.width(24.dp))
      Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        listOf("123", "456", "789", "<0>").forEach { row ->
          Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            row.forEach { k ->
              val label = when (k) { '<' -> "刪除"; '>' -> "確定"; else -> k.toString() }
              Focusable(
                Modifier.size(width = 112.dp, height = 76.dp),
                shape = T.Pill,
                selected = k == '>' && typed.isNotEmpty(),
                fill = if (k in "<>") T.Raised else T.Surface,
                onClick = { when (k) { '<' -> set(typed.dropLast(1)); '>' -> submit(); else -> set(typed + k) } },
              ) { inverted ->
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                  Text(label, style = Name.copy(fontSize = if (k.isDigit()) 32.sp else 24.sp, color = if (inverted) T.Ink else T.Text))
                }
              }
            }
          }
        }
      }
    }
  }
}

/** 密碼輸入框:數字鍵盤、只顯示圓點,鍵盤上的「完成」= 送出 */
@Composable
private fun PinField(value: String, onChange: (String) -> Unit, modifier: Modifier, focused: Boolean, onDone: () -> Unit) {
  BasicTextField(
    value = value,
    onValueChange = onChange,
    modifier = modifier
      .width(420.dp)
      .height(76.dp)
      .border(if (focused) 3.dp else 2.dp, if (focused) T.Text else T.Faint, T.Pill)
      .clip(T.Pill)
      .background(if (focused) T.Lit else T.Surface),
    singleLine = true,
    textStyle = TextStyle(color = T.Text, fontSize = 34.sp, letterSpacing = 8.sp),
    cursorBrush = SolidColor(T.Text),
    visualTransformation = PasswordVisualTransformation('●'),
    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
    keyboardActions = KeyboardActions(onDone = { onDone() }),
    decorationBox = { inner ->
      Box(Modifier.fillMaxSize().padding(horizontal = 28.dp), contentAlignment = Alignment.CenterStart) {
        if (value.isEmpty()) Text(if (focused) "按 OK 叫出鍵盤輸入密碼" else "輸入密碼", style = Body.copy(color = T.Faint))
        inner()
      }
    },
  )
}

// ---------------- 自訂分鐘 ----------------

@Composable
private fun CustomMinutes(start: Int, onDone: (Int) -> Unit) {
  var m by remember { mutableIntStateOf(start) }
  val ok = remember { FocusRequester() }
  LaunchedEffect(Unit) { ok.requestFocus() }
  Column(Modifier.fillMaxSize()) {
    TopBar()
    Spacer(Modifier.height(20.dp))
    Text("看幾分鐘?", style = H1)
    Spacer(Modifier.weight(1f))
    Row(verticalAlignment = Alignment.CenterVertically) {
      Secondary("少 5 分") { m = (m - 5).coerceAtLeast(5) }
      Box(Modifier.width(320.dp), contentAlignment = Alignment.Center) { Minutes(m, 96.sp) }
      Secondary("多 5 分") { m = (m + 5).coerceAtMost(240) }
    }
    Spacer(Modifier.weight(1f))
    Primary("好", enabled = true, width = 240.dp, modifier = Modifier.focusRequester(ok)) { onDone(m) }
  }
}

// ---------------- 計時中右上角 ----------------

@Composable
fun CountdownChip() {
  val s by Store.state.collectAsState()
  val ms = s.leftMs() ?: 0
  val sec = (ms / 1000).toInt()
  val urgent = ms <= s.config.warnMinutes * 60_000L
  // 疊在影片上:亮色配色的淺底在暗畫面上看不清楚,改用暖黑那組深色
  val c = Theme.current.let { if (it.light) Theme.ALL.first() else it }
  Row(
    // 整塊 50% 透明、字很小,不擋畫面
    Modifier.alpha(0.5f).clip(RoundedCornerShape(10.dp)).background(c.surface).padding(horizontal = if (urgent) 12.dp else 9.dp, vertical = if (urgent) 7.dp else 4.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    if (urgent) {
      Text("還剩", style = Body.copy(color = c.muted, fontSize = 10.sp))
      Spacer(Modifier.width(6.dp))
      Text("%d:%02d".format(sec / 60, sec % 60), style = Figure.copy(color = c.accent, fontSize = 17.sp))
    } else {
      // 平常小小的、灰色,不搶畫面
      Text("剩 ${mins(ms)} 分", style = Small.copy(color = c.muted, fontSize = 9.sp, fontFeatureSettings = "tnum"))
    }
  }
}

// ---------------- 元件 ----------------

private val H1 get() = TextStyle(color = T.Text, fontSize = 44.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp)
private val Lead get() = TextStyle(color = T.Text, fontSize = 26.sp, lineHeight = 38.sp)
private val Name get() = TextStyle(color = T.Text, fontSize = 28.sp, fontWeight = FontWeight.SemiBold)
private val Body get() = TextStyle(color = T.Text, fontSize = 20.sp)
private val Small get() = TextStyle(color = T.Text, fontSize = 18.sp)
private val Figure get() = TextStyle(color = T.Amber, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum")

@Composable
private fun Minutes(n: Int, size: TextUnit, label: String? = null) {
  Row {
    if (label != null) Text("$label ", style = Body.copy(color = T.Muted), modifier = Modifier.alignByBaseline())
    Text("$n", style = Figure.copy(fontSize = size), modifier = Modifier.alignByBaseline())
    Text(" 分", style = Body.copy(color = T.Muted), modifier = Modifier.alignByBaseline())
  }
}

/**
 * 可以用遙控器選的東西。selected = 反白(白底);焦點 = 放大 + 變亮 + 白圈。
 * content 拿到 inverted,讓裡面的字跟著換顏色。
 */
@Composable
private fun Focusable(
  modifier: Modifier,
  shape: Shape,
  selected: Boolean = false,
  disabled: Boolean = false,
  fill: Color = T.Surface,
  onClick: () -> Unit,
  content: @Composable (inverted: Boolean) -> Unit,
) {
  var focused by remember { mutableStateOf(false) }
  val bg = when {
    selected -> T.Text
    focused -> T.Lit
    disabled -> T.Ground
    else -> fill
  }
  Box(
    modifier
      .scale(if (focused) 1.05f else 1f)
      .onFocusChanged { focused = it.isFocused }
      .border(if (focused) 3.dp else 0.dp, if (focused) T.Text else Color.Transparent, shape)
      .padding(if (focused) 6.dp else 0.dp)
      .clip(shape)
      .background(bg)
      .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick),
  ) { content(selected) }
}

@Composable
private fun RowScope.Choice(label: String, selected: Boolean, disabled: Boolean, onClick: () -> Unit) {
  Focusable(Modifier.height(72.dp), shape = T.Pill, selected = selected, disabled = disabled, onClick = onClick) { inverted ->
    // 最多三個快速按鈕 + 自訂 + 開始要排得下一行(960dp 寬扣掉兩邊 56dp)
    Box(Modifier.fillMaxHeight().padding(horizontal = 26.dp), contentAlignment = Alignment.Center) {
      Text(label, style = Name.copy(fontSize = 26.sp, color = if (inverted) T.Ink else if (disabled) T.Faint else T.Text))
    }
  }
}

@Composable
private fun Primary(label: String, enabled: Boolean, width: Dp, modifier: Modifier = Modifier, onClick: () -> Unit) {
  Focusable(modifier.width(width).height(76.dp), shape = T.Pill, selected = enabled, fill = T.Raised, onClick = onClick) { inverted ->
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
      Text(label, style = Name.copy(fontSize = 30.sp, color = if (inverted) T.Ink else T.Faint))
    }
  }
}

@Composable
private fun Secondary(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
  Focusable(modifier.height(72.dp), shape = T.Pill, onClick = onClick) { _ ->
    Box(Modifier.fillMaxHeight().padding(horizontal = 36.dp), contentAlignment = Alignment.Center) {
      Text(label, style = Name.copy(fontSize = 26.sp))
    }
  }
}

/** 字首圓圈用的字:「小明」的「小」大家都一樣,取最後一個字 */
private fun initial(name: String) = if (name.length >= 2 && name[0] in "小阿大老") name.last().toString() else name.take(1)

/** 還剩幾分:無條件進位(剩 10 秒也算 1 分) */
private fun mins(ms: Long) = ((ms + 59_999) / 60_000).toInt()

/** 已經看了幾分:無條件捨去,跟爸媽手機頁一致 */
private fun watchedMins(ms: Long) = (ms / 60_000).toInt()

private fun qrBitmap(text: String, px: Int): Bitmap {
  val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, px, px)
  val bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
  for (x in 0 until px) for (y in 0 until px) bmp.setPixel(x, y, if (m[x, y]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt())
  return bmp
}
