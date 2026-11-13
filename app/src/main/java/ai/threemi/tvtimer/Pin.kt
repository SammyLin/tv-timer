package ai.threemi.tvtimer

import android.os.SystemClock

/**
 * 檢查爸媽密碼。手機頁跟電視遙控器共用同一個計數:連錯 5 次鎖 10 分鐘(避免小孩亂猜)。
 * 手機的伺服器在背景執行緒、電視在主執行緒,所以加 synchronized。
 */
object Pin {
  private var wrong = 0
  private var lockedUntil = 0L
  /** 鎖住時的密碼;密碼被重設過就不再擋 */
  private var lockedPin = ""

  /** 回傳 null = 密碼正確,不然是要顯示的錯誤訊息 */
  @Synchronized
  fun check(input: String): String? {
    val pin = Store.state.value.config.pin
    val now = SystemClock.elapsedRealtime()
    if (lockedUntil != 0L && lockedPin != pin) { lockedUntil = 0; wrong = 0 }
    if (now < lockedUntil) return "密碼錯太多次,請 ${(lockedUntil - now) / 60_000 + 1} 分鐘後再試"
    // 手機輸入法可能多帶空白或全形數字,先整理成半形數字再比
    val typed = input.map { if (it in '０'..'９') '0' + (it - '０') else it }.filter { it.isDigit() }.joinToString("")
    if (typed != pin) {
      if (++wrong >= 5) { wrong = 0; lockedUntil = now + 10 * 60_000; lockedPin = pin; return "密碼錯 5 次,請 10 分鐘後再試" }
      return "密碼不對,還可以試 ${5 - wrong} 次"
    }
    wrong = 0
    return null
  }
}
