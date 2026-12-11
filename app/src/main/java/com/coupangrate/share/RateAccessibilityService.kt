package com.coupangrate.share

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.os.Handler
import android.os.HandlerThread
import android.os.PowerManager
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.coupangrate.share.core.OfferTracker

/**
 * 쿠팡이츠 배달파트너 앱 화면의 글자만 읽어서 OfferTracker 에 넘긴다.
 * 화면을 읽기만 하고 절대 대신 누르지 않는다 (performAction 을 쓰지 않는다).
 */
class RateAccessibilityService : AccessibilityService(),
    SharedPreferences.OnSharedPreferenceChangeListener {

    private lateinit var store: Store
    private lateinit var overlay: Overlay
    private lateinit var tracker: OfferTracker
    private lateinit var autoStart: AutoStart
    private lateinit var parser: com.coupangrate.share.core.OfferParser
    private var lastOffer: OfferSnapshot? = null
    private lateinit var addressParser: com.coupangrate.share.core.AddressParser
    private lateinit var pointParser: com.coupangrate.share.core.PointParser
    private lateinit var orderParser: com.coupangrate.share.core.OrderNoParser
    /** 콜 앞뒤 화면 기록용: 최근 화면 3개, 콜이 사라진 뒤 남은 기록 수. */
    private val recentScreens = ArrayDeque<List<String>>()
    private var offerWasVisible = false
    private var afterScreensLeft = 0
    private var lastAddrNote = ""
    private var lastDoneStore: String? = null
    private var lastSwipeLogMs = 0L
    private var lastLearnedOffer = ""
    private val handler = Handler(Looper.getMainLooper())
    /** 화면 글자 모으기는 무거워서(노드마다 시스템 호출) 따로 도는 스레드에서 한다. 멈춤(ANR) 방지. */
    private var readerThread: HandlerThread? = null
    private var reader: Handler? = null
    @Volatile private var pendingScreenPkg: String? = null
    private val screenTask = Runnable { collectInBackground() }

    private val cleanupTask = object : Runnable {
        override fun run() {
            runCatching { Cleanup.maybeRun(this@RateAccessibilityService) }
            handler.postDelayed(this, 6 * 60 * 60 * 1000L)
        }
    }

    private val powerReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) {
            val on = getSystemService(PowerManager::class.java).isPowerSaveMode
            DiagLog.add(this@RateAccessibilityService, "절전 모드 " + if (on) "켜짐" else "꺼짐")
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        running = true
        DiagLog.add(this, "세기 서비스 연결됨")
        installCrashLogger()
        try {
            store = Store(this)
            store.migrateKeywords()
            overlay = Overlay(this, store)
            autoStart = AutoStart(this, store) { overlay.notice(it) }
            buildTracker()
            readerThread = HandlerThread("screen-reader").also { it.start(); reader = Handler(it.looper) }
            store.prefs.registerOnSharedPreferenceChangeListener(this)
            // 끊겼다 다시 붙은 경우에도 표시와 GPS 를 원래대로 되살린다.
            updateOverlay()
            LocationService.sync(this)
            store.diag(Store.D_CONNECTED, clock() + " 연결됨")
            // 하루 한 번 보관 기간 정리 (6시간마다 확인)
            handler.post(cleanupTask)
            val f = IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
            if (android.os.Build.VERSION.SDK_INT >= 33) registerReceiver(powerReceiver, f, RECEIVER_NOT_EXPORTED)
            else registerReceiver(powerReceiver, f)
        } catch (t: Throwable) {
            DiagLog.error(this, "서비스 시작", t)
        }
    }

    /** 처리 못 한 오류로 앱이 죽으면 그 내용을 진단 기록에 남긴다. */
    private fun installCrashLogger() {
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        if (prev is CrashLogger) return
        Thread.setDefaultUncaughtExceptionHandler(CrashLogger(applicationContext, prev))
    }

    private class CrashLogger(val ctx: Context, val prev: Thread.UncaughtExceptionHandler?) :
        Thread.UncaughtExceptionHandler {
        override fun uncaughtException(t: Thread, e: Throwable) {
            DiagLog.error(ctx, "앱이 멈춤 (${t.name})", e)
            prev?.uncaughtException(t, e)
        }
    }

    private fun updateOverlay() {
        if (store.overlayOn && !store.paused) overlay.show() else overlay.hide()
    }

    private fun buildTracker() {
        tracker = OfferTracker(
            offerKeywords = Store.splitKeywords(store.offerKeywords),
            acceptKeywords = Store.splitKeywords(store.acceptKeywords),
            rejectKeywords = Store.splitKeywords(store.rejectKeywords),
            afterAcceptKeywords = Store.splitKeywords(store.afterAcceptKeywords),
            afterRejectKeywords = Store.splitKeywords(store.afterRejectKeywords),
            afterWindowMs = 8_000,
            timeoutMs = store.timeoutSec * 1000L,
            isOrderCode = { com.coupangrate.share.core.OrderNoParser.isStandaloneCode(it) },
            onResult = { r -> handler.post { onResult(r) } },
        )
        parser = CoreBridge.parser(store)
        addressParser = com.coupangrate.share.core.AddressParser(
            Store.splitKeywords(store.addrPickupKeywords), Store.splitKeywords(store.addrDropKeywords),
        )
        orderParser = com.coupangrate.share.core.OrderNoParser(Store.splitKeywords(store.orderKeywords))
        pointParser = com.coupangrate.share.core.PointParser(
            accumulatedKeywords = Store.splitKeywords(store.pointKeywords),
            remainingKeywords = Store.splitKeywords(store.pointSuffixes),
        )
    }

    private fun matches(text: String, keywords: String) =
        Store.splitKeywords(keywords).any { text.contains(it, ignoreCase = true) }

    /** OfferTracker 와 똑같은 기준으로 콜 화면인지 본다. */
    private fun offerVisible(texts: List<String>) = tracker.isOfferScreen(texts)

    private val diagLast = HashMap<String, Long>()

    /** 진단 값은 같은 칸을 3초에 한 번만 저장한다 (화면 바뀔 때마다 쓰면 무거움). */
    private fun diag(key: String, value: String, force: Boolean = false) {
        val now = SystemClock.elapsedRealtime()
        if (!force && now - (diagLast[key] ?: 0L) < 3_000) return
        diagLast[key] = now
        store.diag(key, "${clock()} $value")
    }

    private fun clock() = java.text.SimpleDateFormat("MM-dd HH:mm:ss", java.util.Locale.KOREA)
        .format(java.util.Date())

    private fun onResult(r: OfferTracker.Result) {
        diag(Store.D_RESULT, when (r) {
            OfferTracker.Result.ACCEPT -> "수락으로 셈"
            OfferTracker.Result.REJECT -> "거절로 셈"
            OfferTracker.Result.TIMEOUT -> "시간 초과 거절로 셈"
            OfferTracker.Result.UNKNOWN -> "결과 모름 (안 셈)"
        }, force = true)
        // 판정과 그 근거는 배우기 모드가 아니어도 남긴다 (판정을 맞추는 데 꼭 필요).
        LearnLog.note(this, "자동 판정: " + when (r) {
            OfferTracker.Result.ACCEPT -> "수락"
            OfferTracker.Result.REJECT -> "거절"
            OfferTracker.Result.TIMEOUT -> "시간 초과(거절로 셈)"
            OfferTracker.Result.UNKNOWN -> "결과 모름(안 셈)"
        } + " · 근거: " + tracker.lastReason)
        if (store.paused) return
        if (r == OfferTracker.Result.UNKNOWN) {
            // 수락인지 거절인지 확실하지 않으면 세지 않는다. 틀리게 세는 것보다 낫다.
            // 대신 5초 동안 [수락][거절] 버튼을 띄워 바로 누를 수 있게 한다.
            val offer = lastOffer?.takeIf { SystemClock.elapsedRealtime() - it.timeMs < 3 * 60_000 }
            lastOffer = null
            overlay.setOffer(null)
            if (store.autoCount) {
                overlay.notice("콜 결과 못 읽음 · 아래에서 골라 주세요", warn = true)
                overlay.askResult { accept ->
                    LearnLog.note(this, "직접 고름: " + if (accept) "수락" else "거절")
                    if (accept) {
                        TripRepo.start(this, offer, closePrevious = !store.bundleMode)
                        LocationService.sync(this)
                    }
                    repeat(countFor(offer)) { store.add(accept, auto = false) }
                    overlay.flash(accept)
                }
            }
            return
        }
        val accept = r == OfferTracker.Result.ACCEPT
        val offer = lastOffer?.takeIf { SystemClock.elapsedRealtime() - it.timeMs < 3 * 60_000 }
        lastOffer = null
        overlay.setOffer(null)
        if (accept) {
            // 수락한 콜로 배달 기록 시작. 묶음 배달이 아니면 이전 기록은 마감.
            TripRepo.start(this, offer, closePrevious = !store.bundleMode)
            LocationService.sync(this)
        }
        if (!store.autoCount) return
        repeat(countFor(offer)) { store.add(accept, auto = true) }
        overlay.flash(accept)
    }

    /** 묶음 콜을 몇 건으로 셀지: 기본 콜 1번 = 1건, 설정을 켜면 주문 수만큼. */
    private fun countFor(offer: OfferSnapshot?): Int =
        if (store.bundleCountsEach) (offer?.bundle?.size ?: 1).coerceAtLeast(1) else 1

    private var lastSeenStats = ""
    private var lastViewedCode: String? = null
    private var lastCancelKey = ""
    private var lastCancelLogKey = ""
    /** 최근 2분 안에 본 '취소' 글자 화면 (사유 화면에서 고른 이유를 짐작하려고). */
    private var recentCancelTexts: List<String> = emptyList()
    private var recentCancelMs = 0L

    /**
     * 수락 뒤 취소: 취소가 끝났다는 글자가 보이면 마지막으로 본 주문(주문번호)을 취소로 표시한다.
     * 취소된 주문은 수락률에서 수락 그대로 두고, 취소 건수만 따로 센다.
     * 실기기 취소 화면을 아직 못 봐서 '취소' 글자가 보인 화면은 모두 기록에 남긴다.
     */
    private fun checkCancel(texts: List<String>) {
        val cd = com.coupangrate.share.core.CancelDetector
        if (cd.mentionsCancel(texts)) {
            val key = texts.joinToString("|")
            if (key != lastCancelLogKey) { lastCancelLogKey = key; LearnLog.block(this, "취소 글자 화면", texts) }
            recentCancelTexts = texts
            recentCancelMs = SystemClock.elapsedRealtime()
        }
        val hit = cd.detect(texts, Store.splitKeywords(store.cancelKeywords)) ?: return
        val key = hit + "|" + (lastViewedCode ?: "")
        if (key == lastCancelKey) return
        lastCancelKey = key
        val context = if (SystemClock.elapsedRealtime() - recentCancelMs < 120_000) texts + recentCancelTexts else texts
        val reason = cd.reason(context)
        val t = TripRepo.cancel(this, lastViewedCode, reason, auto = true) ?: run {
            LearnLog.note(this, "취소 글자 '$hit' 를 봤지만 픽업한 주문이거나 대상이 없어 자동 취소하지 않음")
            return
        }
        LocationService.sync(this)
        LearnLog.note(this, "취소 감지: '$hit' → ${t.storeName ?: "-"} ${t.orderNo ?: ""} · $reason")
        DiagLog.add(this, "주문 취소 감지 (${reason})")
        overlay.notice("취소 1건 기록 (수락률 영향 없음)")
        overlay.refreshTrip()
    }

    /** 대기 화면으로 돌아왔을 때, 이번 운행에서 취소된 주문이 있으면 한 번 알려 준다. */
    private fun noticeCancelsOnce() {
        val since = store.prefs.getLong("cancel_notice_ms", 0)
        val n = TripRepo.all(this).count { it.canceled && (it.cancelMs ?: 0) > since }
        if (n <= 0) return
        store.prefs.edit().putLong("cancel_notice_ms", System.currentTimeMillis()).apply()
        overlay.notice("취소 ${n}건 (수락률 영향 없음)")
    }

    /** 쿠팡 화면의 수락률·완료율을 읽어 앱 계산과 비교해 남긴다 (다음에 계산 방식을 맞추려고). */
    private fun recordCoupangStats(texts: List<String>) {
        val st = com.coupangrate.share.core.CoupangStatsParser.parse(texts) ?: return
        val parts = listOfNotNull(st.acceptRate?.let { "수락률 ${Store.pct(it)}%" }, st.completionRate?.let { "완료율 ${Store.pct(it)}%" })
        val key = parts.joinToString(" · ")
        if (key == lastSeenStats) return
        lastSeenStats = key
        store.prefs.edit().putString("coupang_seen", key + " (" + clock().substring(6, 11) + ")").apply()
        val mine = store.result().rate
        val diffText = st.acceptRate?.let { " · 앱 계산 ${Store.pct(mine)}% (차이 ${Store.pct(it - mine)}%p)" } ?: ""
        DiagLog.add(this, "쿠팡 화면 숫자: $key$diffText")
        LearnLog.note(this, "쿠팡 화면 숫자: $key$diffText")
    }

    private fun isTarget(pkg: String) = pkg == store.targetPackage

    /** 배우기 모드에서는 패키지 이름이 틀렸을 수도 있으니 coupang 이 들어간 앱은 다 기록한다. */
    private fun shouldLearn(pkg: String) =
        store.learning && (isTarget(pkg) || pkg.contains("coupang", ignoreCase = true))

    private var errorCount = 0

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return
        if (!::store.isInitialized) return
        try {
            handleEvent(event)
        } catch (t: Throwable) {
            // 오류가 나도 서비스가 죽지 않게 잡고 기록만 한다 (기록이 넘치지 않게 50번까지).
            if (errorCount++ < 50) DiagLog.error(this, "화면 이벤트 처리", t)
        }
    }

    private fun handleEvent(event: AccessibilityEvent) {
        val pkg = event.packageName?.toString() ?: return
        if (pkg == packageName) return
        val target = isTarget(pkg)
        if (target) Health.lastEventMs = System.currentTimeMillis()
        // 누른 버튼 글자는 한 번만 읽는다 (글자가 없으면 설명·id·부모까지 본다).
        val isClick = event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED ||
            event.eventType == AccessibilityEvent.TYPE_VIEW_LONG_CLICKED
        val clickInfo = if (isClick && target) clickEvidence(event) else null
        val clickText = clickInfo?.first ?: ""
        if (clickInfo != null) LearnLog.click(this, pkg, clickText.ifEmpty { "(글자 없음)" } +
            checkedNote(event) + " · 근거: " + clickInfo.second)
        // 온/오프 감지는 멈춤 상태에서도 한다 (쿠팡에서 온 하면 자동 시작).
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) autoStart.onWindow(pkg)
        if (isClick && target) autoStart.onTargetClick(clickText, event)
        if (store.paused) {
            // 멈춤 중에도 쿠팡 화면은 읽어서 온라인으로 바뀌는지 본다 (자동 시작).
            if (target && (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
                    event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED)) {
                val wasPending = pendingScreenPkg != null
                pendingScreenPkg = pkg
                if (!wasPending) reader?.postDelayed(screenTask, 600)
            }
            return
        }
        val learn = shouldLearn(pkg)
        if (!target && pkg.contains("coupang", ignoreCase = true)) diag(Store.D_OTHER_PKG, pkg)
        if (!target && !learn) return

        when (event.eventType) {
            AccessibilityEvent.TYPE_VIEW_SCROLLED, AccessibilityEvent.TYPE_VIEW_SELECTED -> {
                // 밀어서 수락(스와이프)일 수 있다: 무엇을 밀었는지 기록하고, 설명·id 에 수락/거절이 있으면 누름처럼 본다.
                // 콜이 떠 있을 때만 본다 (지도·목록 밀기는 자주 생겨서 늘 보면 무겁다).
                if (!target || !offerWasVisible) return
                val (t, why) = clickEvidence(event, withSubtree = false)
                val nowMs = SystemClock.elapsedRealtime()
                if (nowMs - lastSwipeLogMs > 1_000) {
                    lastSwipeLogMs = nowMs
                    LearnLog.note(this, "밀기/선택 이벤트: ${t.ifEmpty { "(글자 없음)" }} · 근거: $why")
                }
                if (t.isNotEmpty() && (matches(t, store.acceptKeywords) || matches(t, store.rejectKeywords)))
                    tracker.onClick(t, nowMs)
            }
            AccessibilityEvent.TYPE_VIEW_CLICKED, AccessibilityEvent.TYPE_VIEW_LONG_CLICKED -> {
                val text = if (target) clickText else clickedText(event)
                if (learn && !target) LearnLog.click(this, pkg, text.ifEmpty { "(글자 없음)" } + checkedNote(event))
                if (target) diag(Store.D_CLICK, text.ifEmpty { "(글자 없음)" }.take(60), force = true)
                if (target && text.isNotEmpty()) {
                    // 누르기 직전 화면 상태를 먼저 반영한 뒤 클릭을 넘긴다.
                    val p = pendingScreenPkg
                    if (p != null) {
                        reader?.removeCallbacks(screenTask)
                        pendingScreenPkg = null
                        collectTexts(p)?.let { processScreen(p, it, SystemClock.elapsedRealtime()) }
                    }
                    tracker.onClick(text, SystemClock.elapsedRealtime())
                    if (matches(text, store.doneKeywords)) onDelivered()
                }
            }
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> {
                // 화면이 바뀔 때마다 바로 읽으면 반쯤 그려진 화면을 볼 수 있어 잠깐 기다린다.
                // 이미 읽기가 예약돼 있으면 미루지 않는다: 지도·시계처럼 쉬지 않고 바뀌는 화면에서도
                // 0.3초마다는 꼭 읽게 (예전에는 계속 미뤄져 콜 화면을 못 읽을 수 있었다).
                val wasPending = pendingScreenPkg != null
                pendingScreenPkg = pkg
                if (!wasPending) reader?.postDelayed(screenTask, 300)
            }
        }
    }

    /** 스위치(온/오프 같은)를 눌렀으면 눌린 뒤 상태를 기록에 붙인다. */
    private fun checkedNote(event: AccessibilityEvent): String {
        val checkable = runCatching { event.source?.isCheckable == true }.getOrDefault(false)
        return if (!checkable) "" else if (event.isChecked) " [스위치 켜짐]" else " [스위치 꺼짐]"
    }

    /** 읽는 스레드에서: 화면 글자를 모은 뒤 처리는 메인 스레드로 넘긴다. */
    private fun collectInBackground() {
        val pkg = pendingScreenPkg ?: return
        pendingScreenPkg = null
        val now = SystemClock.elapsedRealtime()
        val texts = try {
            collectTexts(pkg)
        } catch (t: Throwable) {
            if (errorCount++ < 50) DiagLog.error(this, "화면 글자 읽기", t)
            null
        } ?: return
        handler.post {
            try {
                processScreen(pkg, texts, now)
            } catch (t: Throwable) {
                if (errorCount++ < 50) DiagLog.error(this, "화면 처리", t)
            }
        }
    }

    private fun collectTexts(pkg: String): List<String>? {
        val root = rootInActiveWindow ?: return null
        if (root.packageName?.toString() != pkg) return null
        val texts = ArrayList<String>()
        collect(root, texts, 0)
        return texts
    }

    private fun processScreen(pkg: String, texts: List<String>, now: Long) {
        if (isTarget(pkg)) autoStart.onTargetScreen(texts)
        if (store.paused) return
        val snap = CoreBridge.parse(parser, texts, now)
        if (shouldLearn(pkg)) {
            LearnLog.screen(this, pkg, texts)
            // 금액·거리를 어떻게 읽었는지도 남긴다 (실제 쿠팡 글자 맞추기용).
            val read = "금액=${snap.fee ?: "-"} (글자: ${snap.rawFee ?: "-"}), " +
                "거리=${snap.distanceKm ?: "-"}km (글자: ${snap.rawDist ?: "-"}), " +
                "픽업=${snap.pickupKm ?: "-"} 배달=${snap.dropKm ?: "-"}, 콜화면=${offerVisible(texts)}"
            if ((snap.fee != null || snap.distanceKm != null) && read != lastLearnedOffer) {
                lastLearnedOffer = read
                LearnLog.note(this, "읽은 값: $read")
            }
        }
        if (!isTarget(pkg)) return
        diag(Store.D_SCREEN, "글자 ${texts.size}개")
        val isOffer = offerVisible(texts)
        logCallContext(texts, isOffer)
        val addr = addressParser.parse(texts)
        val orderNo = orderParser.parse(texts)
        val codes = com.coupangrate.share.core.OrderNoParser.allCodes(texts)
        if (codes.size == 1) {
            lastViewedCode = codes.first()
            // "고객님께 배달중" 화면 = 그 주문은 픽업을 마쳤다 → 그 뒤로는 자동 취소하지 않는다.
            if (texts.any { it.contains("고객님께 배달중") }) TripRepo.markPickedUp(this, codes.first())
        }
        if (isOffer) {
            diag(Store.D_OFFER, CoreBridge.offerLine(snap).ifEmpty { "금액 못 읽음" })
            val withAddr = snap.copy(storeName = addr.storeName, pickupAddr = addr.pickupAddress,
                dropAddr = addr.dropAddress, orderNo = orderNo)
            if (snap.fee != null || snap.distanceKm != null) lastOffer = withAddr
            overlay.setOffer(lastOffer ?: withAddr)
        } else {
            overlay.setOffer(null)
            // 배달 중 화면: 가게 이름·주소를 진행 중 배달에 저장
            if (addr.pickupAddress != null || addr.dropAddress != null || addr.storeName != null || orderNo != null) {
                TripRepo.fillAddress(this, addr.storeName, addr.pickupAddress, addr.dropAddress, orderNo,
                    com.coupangrate.share.core.OrderNoParser.allCodes(texts).size)
            }
            // 포인트: "3000P 누적"(리워드 탭)을 그대로, 없으면 홈의 "50P 남음"으로 (목표 - 남음) 계산
            pointParser.parse(texts)?.let { p ->
                p.needed?.let { if (it > 0) store.pointsNeeded = it }
                val need = p.needed ?: store.pointsNeeded
                val value = p.accumulated ?: p.remaining?.let { r -> if (need > 0) need - r else null }
                val raw = if (p.accumulated != null) p.raw else "${p.raw} (목표 ${need}P - 남음)"
                if (value != null && PointRepo.add(this, value, raw)) LearnLog.note(this, "포인트 읽음: ${value}P (글자: $raw)")
            }
            recordCoupangStats(texts)
            // 안전장치: 쿠팡이 대기·오프라인 화면으로 돌아왔는데 아직 열린 배달이 있으면 모두 마감한다
            // (완료 화면을 못 잡은 주문도 여기서 끝나서, 떠 있는 표시의 [완료] 줄이 사라진다).
            val idle = com.coupangrate.share.core.ScreenMarks.hasAny(texts,
                com.coupangrate.share.core.CoupangDefaults.split(com.coupangrate.share.core.CoupangDefaults.ON_SCREEN) +
                    com.coupangrate.share.core.CoupangDefaults.split(com.coupangrate.share.core.CoupangDefaults.OFF_SCREEN))
            if (idle && TripRepo.openTrips(this).isNotEmpty()) {
                val n = TripRepo.closeAll(this, reason = "쿠팡 대기 화면으로 돌아옴")
                LocationService.sync(this)
                LearnLog.note(this, "대기 화면이라 열린 배달 ${n}건 마감")
                overlay.refreshTrip()
            }
            if (idle) noticeCancelsOnce()
            checkCancel(texts)
            // 배달 완료 화면 ("가게이름 배달 완료" + 금액): 그 가게의 진행 중 배달을 마감
            com.coupangrate.share.core.ScreenMarks.deliveredStore(texts, Store.splitKeywords(store.doneKeywords))
                ?.let { storeName ->
                    if (storeName != lastDoneStore) {
                        lastDoneStore = storeName
                        val t = TripRepo.closeByStore(this, storeName)
                        if (t != null) {
                            LocationService.sync(this)
                            LearnLog.note(this, "배달 완료 화면 감지: $storeName · 실제 ${TripRepo.km(t.realKm)}km")
                            overlay.refreshTrip()
                        }
                    }
                }
        }
        val addrNote = "가게=${addr.storeName ?: "-"} 픽업=${addr.pickupAddress ?: "-"} 배달=${addr.dropAddress ?: "-"} 주문번호=${orderNo ?: "-"}"
        if ((addr.pickupAddress != null || addr.dropAddress != null || orderNo != null) && addrNote != lastAddrNote) {
            lastAddrNote = addrNote
            LearnLog.note(this, "읽은 주소: $addrNote")
        }
        tracker.onScreen(texts, now)
    }

    /** 쿠팡의 "배달 완료" 버튼을 누르면 가장 오래된 진행 중 배달을 마감한다. */
    private fun onDelivered() {
        val t = TripRepo.closeOldest(this) ?: return
        LocationService.sync(this)
        if (store.learning) LearnLog.note(this, "배달 완료 감지: 실제 ${TripRepo.km(t.realKm)}km")
        overlay.refreshTrip()
    }

    private fun collect(node: AccessibilityNodeInfo?, out: MutableList<String>, depth: Int) {
        if (node == null || depth > 40 || out.size > 400) return
        node.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { out += it }
        node.contentDescription?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let {
            if (out.lastOrNull() != it) out += it
        }
        for (i in 0 until node.childCount) collect(node.getChild(i), out, depth + 1)
    }

    /** 콜 화면 앞 3화면과 뒤 3화면의 글자 전부를 기록에 남긴다 (배우기 모드가 아니어도). */
    private fun logCallContext(texts: List<String>, isOffer: Boolean) {
        if (isOffer && !offerWasVisible) {
            recentScreens.forEachIndexed { i, s -> LearnLog.block(this, "콜 앞 화면 ${recentScreens.size - i}", s) }
            LearnLog.block(this, "콜 화면", texts)
            recentScreens.clear()
        } else if (!isOffer && offerWasVisible) {
            afterScreensLeft = 3
        }
        if (!isOffer) {
            if (afterScreensLeft > 0 && recentScreens.lastOrNull() != texts) {
                LearnLog.block(this, "콜 뒤 화면 ${4 - afterScreensLeft}", texts)
                afterScreensLeft--
            }
            if (recentScreens.lastOrNull() != texts) {
                recentScreens.addLast(texts)
                while (recentScreens.size > 3) recentScreens.removeFirst()
            }
        }
        offerWasVisible = isOffer
    }

    /**
     * 누른(밀은) 것의 글자와 판단 근거.
     * 글자 → 설명 → 안쪽 글자 → id(accept/reject) → 부모 글자 순서로 찾는다.
     */
    private fun clickEvidence(event: AccessibilityEvent, withSubtree: Boolean = true): Pair<String, String> {
        val ev = event.text.joinToString(" ") { it.toString() }.trim()
        val evDesc = event.contentDescription?.toString()?.trim().orEmpty()
        val src = runCatching { event.source }.getOrNull()
        val srcText = src?.text?.toString()?.trim().orEmpty()
        val srcDesc = src?.contentDescription?.toString()?.trim().orEmpty()
        val srcId = src?.viewIdResourceName.orEmpty()
        val inner = if (withSubtree && src != null) ArrayList<String>().also { collect(src, it, 34) }
            .joinToString(" ").take(200) else ""
        val parents = ArrayList<String>()
        var parentIds = ""
        var p = runCatching { src?.parent }.getOrNull()
        for (k in 0 until 2) {
            if (p == null) break
            p.viewIdResourceName?.let { parentIds += "$it " }
            p.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { parents += it }
            p.contentDescription?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { parents += it }
            p = runCatching { p?.parent }.getOrNull()
        }
        val fromId = idMeaning(srcId) ?: idMeaning(parentIds)
        val text = listOf(ev, evDesc, srcText, srcDesc, inner, fromId.orEmpty(), parents.joinToString(" "))
            .firstOrNull { it.isNotEmpty() }.orEmpty().take(200)
        val why = "이벤트글자='$ev' 설명='$evDesc' 노드글자='$srcText' 노드설명='$srcDesc' id=$srcId " +
            "안쪽='${inner.take(80)}' 부모id=${parentIds.trim()} 부모글자='${parents.joinToString("|").take(80)}' " +
            "종류=${event.className} 이벤트=${AccessibilityEvent.eventTypeToString(event.eventType)}"
        return text to why
    }

    /** 버튼 id 이름으로 수락/거절을 짐작한다 (예: btn_accept, rejectButton). */
    private fun idMeaning(id: String): String? {
        val s = id.lowercase()
        return when {
            listOf("reject", "decline", "refuse", "deny").any { s.contains(it) } -> "거절"
            listOf("accept", "confirm_order", "take_order").any { s.contains(it) } -> "수락"
            else -> null
        }
    }

    private fun clickedText(event: AccessibilityEvent): String {
        val fromEvent = event.text.joinToString(" ") { it.toString() }.trim()
        if (fromEvent.isNotEmpty()) return fromEvent
        event.contentDescription?.toString()?.trim()?.let { if (it.isNotEmpty()) return it }
        val list = ArrayList<String>()
        collect(event.source, list, 30)
        return list.joinToString(" ").take(200)
    }

    override fun onSharedPreferenceChanged(prefs: SharedPreferences?, key: String?) {
        when (key) {
            Store.K_OFFER_KW, Store.K_ACCEPT_KW, Store.K_REJECT_KW, Store.K_PACKAGE,
            Store.K_FEE_KW, Store.K_TOTAL_KW, Store.K_PICKUP_KW, Store.K_DROP_KW,
            Store.K_TIMEOUT, Store.K_AFTER_KW, Store.K_AFTER_REJECT_KW, Store.K_ADDR_PICKUP_KW,
            Store.K_ADDR_DROP_KW, Store.K_ORDER_KW, Store.K_POINT_KW, Store.K_POINT_SUFFIX -> buildTracker()
            TripRepo.K_VERSION -> overlay.refreshTrip()
            Store.K_OVERLAY, Store.K_PAUSED -> {
                if (store.paused) {
                    reader?.removeCallbacks(screenTask)
                    pendingScreenPkg = null
                    buildTracker() // 반쯤 본 콜 상태를 버린다
                    lastOffer = null
                    overlay.setOffer(null)
                    TripRepo.closeAll(this, reason = "앱 종료·오프") // 종료하면 GPS 도 멈춘다
                    autoStart.cancel()
                    if (store.shiftActive) store.shiftActive = false
                    store.lastStopMs = System.currentTimeMillis()
                }
                LocationService.sync(this)
                updateOverlay()
            }
            Store.K_EVENTS, Store.K_PREV_A, Store.K_PREV_R, Store.K_BASE_A, Store.K_BASE_R,
            Store.K_COMPACT -> overlay.refresh()
        }
    }

    override fun onInterrupt() {
        DiagLog.add(this, "세기 서비스 중단 신호(onInterrupt)")
    }

    override fun onUnbind(intent: Intent?): Boolean {
        running = false
        DiagLog.add(this, "세기 서비스 끊김 (접근성 꺼짐 또는 폰이 멈춤)")
        if (::store.isInitialized) store.diag(Store.D_CONNECTED, clock() + " 끊김")
        return super.onUnbind(intent)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_COMPLETE) DiagLog.add(this, "메모리 부족 신호 ($level)")
    }

    override fun onDestroy() {
        running = false
        DiagLog.add(this, "세기 서비스 종료(onDestroy)")
        handler.removeCallbacksAndMessages(null)
        readerThread?.quitSafely()
        runCatching { unregisterReceiver(powerReceiver) }
        if (::store.isInitialized) store.prefs.unregisterOnSharedPreferenceChangeListener(this)
        if (::overlay.isInitialized) overlay.hide()
        if (::autoStart.isInitialized) autoStart.cancel()
        super.onDestroy()
    }

    companion object {
        @Volatile var running = false
    }
}
