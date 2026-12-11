package com.coupangrate.share

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.view.Gravity
import android.widget.HorizontalScrollView
import android.widget.ImageView
import androidx.core.content.FileProvider
import java.io.File
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 배달 기록: 건마다 금액·쿠팡거리·실제거리·차이·원/km, 오늘 합계, 고치기/지우기, CSV 보내기. */
class TripsActivity : Activity(), SharedPreferences.OnSharedPreferenceChangeListener {
    private lateinit var store: Store
    private lateinit var totalBox: TextView
    private lateinit var listBox: LinearLayout
    private lateinit var search: EditText
    private val dayFmt = SimpleDateFormat("M월 d일 (E)", Locale.KOREA)
    private val timeFmt = SimpleDateFormat("M/d HH:mm", Locale.KOREA)
    private val hmFmt = SimpleDateFormat("HH:mm", Locale.KOREA)

    /** 카메라·갤러리에서 돌아올 때 어느 배달에 붙일지 (앱이 잠깐 꺼져도 남게 저장). */
    private var pendingTripId: Long = 0L
    private var pendingCameraName: String? = null
    private val thumbCache = HashMap<String, Bitmap?>()

    companion object {
        private const val REQ_CAMERA = 31
        private const val REQ_GALLERY = 32
        private const val PURGE_DAYS = 3
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putLong("pendingTripId", pendingTripId)
        out.putString("pendingCameraName", pendingCameraName)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        savedInstanceState?.let {
            pendingTripId = it.getLong("pendingTripId", 0L)
            pendingCameraName = it.getString("pendingCameraName")
        }
        val col = Ui.tabPage(this, Ui.Tab.TRIPS)
        val csv = Ui.pill(this, "📤 CSV", Ui.GREEN, R.color.positive_soft).apply {
            setOnClickListener {
                val i = TripRepo.csvShareIntent(this@TripsActivity)
                if (i == null) toast("아직 기록이 없어요") else startActivity(i)
            }
        }
        val purge = Ui.pill(this, "🗑 정리", Ui.RED, R.color.negative_soft).apply { setOnClickListener { purgeDialog() } }
        col.addView(Ui.header(this, "배달 기록", csv, purge))
        totalBox = Ui.text(this, "", 17f, color = Ui.INK)
        val totalCard = Ui.card(this)
        totalCard.addView(Ui.text(this, "오늘", 14f, color = Ui.SUB).apply { setPadding(0, 0, 0, 0) })
        totalCard.addView(totalBox)
        col.addView(totalCard)

        // 시간대별 활동 지역 그래프
        col.addView(Ui.gap(this, 12f))
        col.addView(chartCard())

        col.addView(Ui.text(this,
            "한 건을 누르면 고치거나 지우고, 길게 누르면 취소로 표시해요. 빨간 차이 = 실제로 더 달림.\n" +
                "[🗑 정리] = ${PURGE_DAYS}일 지난 기록 중 메모·사진 없는 것만 지워요 (저절로는 안 지워요).", 13f, color = Ui.SUB))
        // 주소·주문번호·가게 이름으로 찾기
        search = Ui.field(this, "").apply {
            hint = "🔍 주소 · 주문번호 · 가게 · 메모로 찾기"
            textSize = 17f
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = Ui.dp(this@TripsActivity, 14f).toFloat(); setColor(Ui.color(this@TripsActivity, R.color.surface))
                setStroke(Ui.size(this@TripsActivity, R.dimen.border), Ui.color(this@TripsActivity, Ui.LINE))
            }
            val p = Ui.dp(this@TripsActivity, 14f)
            setPadding(p, p, p, p)
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: android.text.Editable?) = refresh()
            })
        }
        col.addView(Ui.gap(this, 4f))
        col.addView(search)
        listBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(listBox)
    }

    override fun onResume() {
        super.onResume()
        store.prefs.registerOnSharedPreferenceChangeListener(this)
        refresh()
    }

    override fun onPause() {
        store.prefs.unregisterOnSharedPreferenceChangeListener(this)
        super.onPause()
    }

    override fun onSharedPreferenceChanged(p: SharedPreferences?, key: String?) {
        if (key == TripRepo.K_VERSION) refresh()
    }

    private fun refresh() {
        drawChart()
        val all = TripRepo.all(this).sortedByDescending { it.startMs }
        val today = summarizeToday(all)
        val cxToday = today.cancelled
        val units = today.units
        // 평균 원/km 는 금액과 거리가 둘 다 있는 건만으로 계산한다.
        val withFeeC = units.filter { it.fee != null && (it.coupangKm ?: 0.0) > 0 }
        val withFeeR = units.filter { it.fee != null && it.realKm > 0 }
        val avgC = CoreBridge.wonPerKm(withFeeC.sumOf { it.fee!! }, withFeeC.sumOf { it.coupangKm!! })
        val avgR = CoreBridge.wonPerKm(withFeeR.sumOf { it.fee!! }, withFeeR.sumOf { it.realKm })
        totalBox.text = "${today.orders}건 · ${TripRepo.won(today.fee)}원\n" +
            (if (cxToday.isNotEmpty()) "취소 ${cxToday.size}건 (금액 ${TripRepo.won(cxToday.sumOf { it.fee ?: 0 })}원 빠짐)\n" else "") +
            "쿠팡 거리 ${TripRepo.km(today.coupangKm)}km · 실제 ${TripRepo.km(today.realKm)}km\n" +
            "평균 원/km: 쿠팡 ${avgC?.let { TripRepo.won(it) } ?: "-"} · 실제 ${avgR?.let { TripRepo.won(it) } ?: "-"}"

        listBox.removeAllViews()
        if (all.isEmpty()) {
            listBox.addView(Ui.text(this, "\n아직 기록이 없어요. 쿠팡에서 콜을 수락하면 여기에 쌓여요.", 18f, color = Ui.GRAY))
            return
        }
        val q = search.text.toString().trim()
        val shown = all.filter {
            com.coupangrate.share.core.Retention.matches(q, it.pickupAddr, it.dropAddr, it.orderNo, it.storeName, it.memo)
        }
        if (shown.isEmpty()) {
            listBox.addView(Ui.text(this, "\n'$q' 로 찾은 배달이 없어요.", 18f, color = Ui.GRAY))
            return
        }
        // 날짜별로 묶어서 보여 준다 (오늘 / 어제 / 날짜)
        var lastDay = ""
        var lastBundle: Long? = null
        for (t in shown.take(300)) {
            val day = dayLabel(t.startMs)
            if (day != lastDay) {
                lastDay = day
                lastBundle = null
                listBox.addView(Ui.gap(this, 16f))
                listBox.addView(Ui.text(this, "📅 $day", 19f, bold = true, color = Ui.INK))
            }
            if (t.bundleId != null && t.bundleId != lastBundle) {
                lastBundle = t.bundleId
                listBox.addView(Ui.gap(this, 10f))
                listBox.addView(bundleCard(all.filter { it.bundleId == t.bundleId }))
            }
            listBox.addView(Ui.gap(this, 8f))
            listBox.addView(tripCard(t))
        }
    }

    /** 묶음 머리 카드: 합계 금액·쿠팡 거리·실제 거리(같이 달린 길은 한 번만)·원/km. */
    private fun bundleCard(g: List<Trip>): LinearLayout {
        val card = Ui.card(this)
        val u = TripRepo.units(g).first()
        val open = g.any { it.open }
        card.addView(Ui.text(this, "📦 묶음 ${g.first().bundleSize ?: g.size}건" + (if (open) "  🚗 진행 중" else ""),
            21f, bold = true, color = Ui.BLUE))
        card.addView(Ui.text(this, "합계 " + (u.fee?.let { TripRepo.won(it) + "원" } ?: "?") +
            " · 쿠팡 ${u.coupangKm?.let { TripRepo.km(it) + "km" } ?: "?"} · 실제 ${TripRepo.km(u.realKm)}km", 20f, bold = true))
        CoreBridge.diff(u.coupangKm, u.realKm)?.let { (km, _) ->
            val sign = if (km > 0) "+" else ""
            card.addView(Ui.text(this, "차이 $sign${TripRepo.km(km)}km", 18f, bold = true,
                color = if (km > 0.05) Ui.RED else Ui.GREEN))
        }
        val wc = CoreBridge.wonPerKm(u.fee, u.coupangKm)
        val wr = CoreBridge.wonPerKm(u.fee, u.realKm)
        card.addView(Ui.text(this,
            "원/km: 쿠팡 기준 ${wc?.let { TripRepo.won(it) } ?: "-"} · 실제 기준 ${wr?.let { TripRepo.won(it) } ?: "-"}", 17f))
        card.addView(Ui.text(this, "같이 달린 길은 한 번만 셉니다. 아래는 주문별 가게·주소·주문번호.", 14f, color = Ui.GRAY))
        return card
    }

    private fun tripCard(t: Trip): LinearLayout {
        val card = Ui.card(this)
        val time = hmFmt.format(Date(t.startMs)) +
            (t.endMs?.let { " ~ " + hmFmt.format(Date(it)) } ?: "  🚗 진행 중")
        card.addView(Ui.text(this, time, 20f, bold = true))
        if (t.canceled) {
            (card.background as? android.graphics.drawable.GradientDrawable)?.setColor(Ui.color(this, R.color.negative_soft))
            card.addView(Ui.text(this, "❌ 취소 · ${t.cancelReason ?: "이유 모름"}" +
                (t.cancelMs?.let { " · " + hmFmt.format(Date(it)) } ?: "") + "  (수락률 영향 없음, 금액 합계에서 뺌)",
                17f, bold = true, color = Ui.RED))
        } else {
            t.endReason?.takeIf { it != "완료 화면" }?.let { card.addView(Ui.text(this, "(마감: $it)", 14f, color = Ui.GRAY)) }
        }
        // 배달 실수 확인용: 주문번호·가게·주소를 크게
        t.orderNo?.let { card.addView(Ui.text(this, "주문번호 $it", 24f, bold = true, color = Ui.RED)) }
        t.storeName?.let { card.addView(Ui.text(this, "🏪 $it", 20f, bold = true)) }
        t.pickupAddr?.let { card.addView(Ui.text(this, "픽업: $it", 19f)) }
        t.dropAddr?.let { card.addView(Ui.text(this, "배달: $it", 21f, bold = true)) }
        if (t.bundleId != null) {
            // 묶음의 한 건: 금액만 따로, 거리는 위 묶음 합계로 본다.
            card.addView(Ui.text(this, (t.fee?.let { TripRepo.won(it) + "원" } ?: "금액 ?") +
                " · 📦 묶음 ${t.bundleSize ?: "?"}건 중 하나 (거리는 위 묶음 합계)", 18f, bold = true))
            addNoteViews(card, t)
            card.setOnClickListener { edit(t) }
            card.setOnLongClickListener { cancelDialog(t); true }
            return card
        }
        card.addView(Ui.text(this,
            (t.fee?.let { TripRepo.won(it) + "원" } ?: "금액 ?") +
                " · 쿠팡 ${t.coupangKm?.let { TripRepo.km(it) + "km" } ?: "?"}" +
                " · 실제 ${TripRepo.km(t.realKm)}km", 20f, bold = true))
        val d = CoreBridge.diff(t.coupangKm, t.realKm)
        if (d != null) {
            val (km, pct) = d
            val sign = if (km > 0) "+" else ""
            card.addView(Ui.text(this,
                "차이 $sign${TripRepo.km(km)}km" + (pct?.let { " ($sign${String.format(Locale.US, "%.0f", it)}%)" } ?: ""),
                18f, bold = true, color = if (km > 0.05) Ui.RED else Ui.GREEN))
        }
        val wc = CoreBridge.wonPerKm(t.fee, t.coupangKm)
        val wr = CoreBridge.wonPerKm(t.fee, t.realKm)
        card.addView(Ui.text(this,
            "원/km: 쿠팡 기준 ${wc?.let { TripRepo.won(it) } ?: "-"} · 실제 기준 ${wr?.let { TripRepo.won(it) } ?: "-"}", 17f))
        addNoteViews(card, t)
        card.setOnClickListener { edit(t) }
        card.setOnLongClickListener { cancelDialog(t); true }
        return card
    }

    // ───────── 메모·사진 ─────────

    /** 카드 아래: 메모 글, 사진 작은 그림들, [📝 메모] [📷 사진] 버튼. */
    private fun addNoteViews(card: LinearLayout, t: Trip) {
        t.memo?.let { card.addView(Ui.text(this, "📝 $it", 19f, bold = true, color = Ui.BLUE)) }
        if (t.photos.isNotEmpty()) {
            val strip = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            val size = Ui.dp(this, 96f)
            for (name in t.photos) {
                val f = TripRepo.photoFile(this, t.id, name)
                val iv = ImageView(this).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    setBackgroundColor(0xFFDDDDDD.toInt())
                    thumb(f)?.let { setImageBitmap(it) }
                    setOnClickListener { viewPhoto(f) }
                    setOnLongClickListener { photoDialog(t, name); true }
                }
                strip.addView(iv, LinearLayout.LayoutParams(size, size).apply { marginEnd = Ui.dp(this@TripsActivity, 8f) })
            }
            card.addView(HorizontalScrollView(this).apply { addView(strip) })
            card.addView(Ui.text(this, "사진 ${t.photos.size}장 · 누르면 크게, 길게 누르면 보내기·지우기", 14f, color = Ui.GRAY))
        }
        card.addView(Ui.gap(this, 6f))
        card.addView(Ui.row(this,
            Ui.button(this, if (t.memo == null) "📝 메모" else "📝 메모 고치기", Ui.BLUE, 17f) { memoDialog(t) },
            Ui.button(this, "📷 사진 넣기", Ui.BLUE, 17f) { photoSourceDialog(t) },
        ))
    }

    private fun memoDialog(t: Trip) {
        val input = EditText(this).apply {
            setText(t.memo ?: "")
            textSize = 20f
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 3
            gravity = Gravity.TOP
            hint = "예: 순서 바꿔 먼저 감. 쿠팡에 사진 못 올림. 문 앞 두고 옴"
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val p = Ui.dp(this@TripsActivity, 20f)
            setPadding(p, p / 2, p, 0)
            addView(input)
        }
        val b = AlertDialog.Builder(this)
            .setTitle("메모 · " + (t.dropAddr ?: t.storeName ?: hmFmt.format(Date(t.startMs))))
            .setView(box)
            .setPositiveButton("저장") { _, _ ->
                TripRepo.setMemo(this, t.id, input.text.toString())
                toast(if (input.text.isBlank()) "메모를 지웠어요" else "메모 저장했어요")
            }
            .setNegativeButton("닫기", null)
        if (t.memo != null) b.setNeutralButton("메모 지우기") { _, _ ->
            AlertDialog.Builder(this).setMessage("메모를 지울까요?")
                .setPositiveButton("지우기") { _, _ -> TripRepo.setMemo(this, t.id, null); toast("메모를 지웠어요") }
                .setNegativeButton("취소", null).show()
        }
        b.show()
    }

    private fun photoSourceDialog(t: Trip) {
        AlertDialog.Builder(this)
            .setTitle("사진 넣기 · " + (t.dropAddr ?: t.storeName ?: hmFmt.format(Date(t.startMs))))
            .setItems(arrayOf("📷 지금 카메라로 찍기", "🖼 갤러리에서 고르기 (여러 장 가능)")) { _, i ->
                if (i == 0) takePhoto(t) else pickPhotos(t)
            }
            .setNegativeButton("닫기", null).show()
    }

    private fun takePhoto(t: Trip) {
        val f = TripRepo.newPhotoFile(this, t.id)
        val uri = FileProvider.getUriForFile(this, "${packageName}.files", f)
        pendingTripId = t.id
        pendingCameraName = f.name
        val i = Intent(MediaStore.ACTION_IMAGE_CAPTURE).apply {
            putExtra(MediaStore.EXTRA_OUTPUT, uri)
            clipData = ClipData.newRawUri("photo", uri)
            addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching { startActivityForResult(i, REQ_CAMERA) }.onFailure {
            toast("카메라 앱을 열지 못했어요. 갤러리에서 골라 주세요")
        }
    }

    private fun pickPhotos(t: Trip) {
        pendingTripId = t.id
        val i = Intent(Intent.ACTION_GET_CONTENT).apply {
            type = "image/*"
            addCategory(Intent.CATEGORY_OPENABLE)
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        }
        runCatching { startActivityForResult(Intent.createChooser(i, "사진 고르기"), REQ_GALLERY) }.onFailure {
            toast("갤러리를 열지 못했어요")
        }
    }

    @Deprecated("Activity 기본 방식")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val id = pendingTripId
        if (id == 0L) return
        when (requestCode) {
            REQ_CAMERA -> {
                val name = pendingCameraName ?: return
                val f = TripRepo.photoFile(this, id, name)
                if (resultCode == RESULT_OK && f.exists() && f.length() > 0) {
                    TripRepo.addPhoto(this, id, name); toast("사진 넣었어요")
                } else f.delete()
            }
            REQ_GALLERY -> {
                if (resultCode != RESULT_OK || data == null) return
                val uris = mutableListOf<Uri>()
                data.clipData?.let { c -> for (k in 0 until c.itemCount) uris += c.getItemAt(k).uri }
                if (uris.isEmpty()) data.data?.let { uris += it }
                var n = 0
                uris.forEachIndexed { k, u ->
                    // 갤러리 원본을 앱 안으로 복사한다 (갤러리에서 지워도 기록 사진은 남게).
                    val f = TripRepo.newPhotoFile(this, id, System.currentTimeMillis() + k)
                    val ok = runCatching {
                        contentResolver.openInputStream(u)!!.use { inp -> f.outputStream().use { inp.copyTo(it) } }
                        f.length() > 0
                    }.getOrDefault(false)
                    if (ok && TripRepo.addPhoto(this, id, f.name)) n++ else f.delete()
                }
                toast(if (n > 0) "사진 ${n}장 넣었어요" else "사진을 넣지 못했어요")
            }
        }
        pendingTripId = 0L
        pendingCameraName = null
    }

    private fun uriOf(f: File) = FileProvider.getUriForFile(this, "${packageName}.files", f)

    private fun viewPhoto(f: File) {
        val i = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uriOf(f), "image/jpeg")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching { startActivity(i) }.onFailure { toast("사진 보는 앱을 열지 못했어요") }
    }

    private fun photoDialog(t: Trip, name: String) {
        val f = TripRepo.photoFile(this, t.id, name)
        AlertDialog.Builder(this)
            .setTitle("사진")
            .setItems(arrayOf("🔍 크게 보기", "📤 보내기 (카톡·쿠팡 문의 등)", "🗑 이 사진 지우기")) { _, i ->
                when (i) {
                    0 -> viewPhoto(f)
                    1 -> {
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "image/jpeg"
                            putExtra(Intent.EXTRA_STREAM, uriOf(f))
                            t.memo?.let { putExtra(Intent.EXTRA_TEXT, it) }
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        startActivity(Intent.createChooser(send, "사진 보내기"))
                    }
                    else -> AlertDialog.Builder(this).setMessage("이 사진을 지울까요?")
                        .setPositiveButton("지우기") { _, _ ->
                            TripRepo.removePhoto(this, t.id, name); thumbCache.remove(f.path); toast("사진을 지웠어요")
                        }
                        .setNegativeButton("취소", null).show()
                }
            }
            .setNegativeButton("닫기", null).show()
    }

    /** 작은 그림 (작게 읽고, 사진 방향 정보대로 돌린다). */
    private fun thumb(f: File): Bitmap? = thumbCache.getOrPut(f.path) {
        runCatching {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(f.path, o)
            var sample = 1
            while (o.outWidth / (sample * 2) >= 200 && o.outHeight / (sample * 2) >= 200) sample *= 2
            val bm = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample })
                ?: return@runCatching null
            val deg = when (ExifInterface(f.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
            if (deg == 0f) bm else Bitmap.createBitmap(bm, 0, 0, bm.width, bm.height, Matrix().apply { postRotate(deg) }, true)
        }.getOrNull()
    }

    // ───────── 시간대별 활동 지역 그래프 ─────────

    private enum class Period(val label: String) { TODAY("오늘"), YESTERDAY("어제"), WEEK("이번주"), DAYS7("7일") }
    private var period = Period.TODAY
    private lateinit var chart: HourChart
    private lateinit var legend: LinearLayout
    private lateinit var chartSub: TextView
    private val periodBtns = HashMap<Period, TextView>()

    /** 동네 색 (많이 간 순서대로). */
    private val palette = intArrayOf(
        0xFF2563EB.toInt(), 0xFFF97316.toInt(), 0xFF10B981.toInt(),
        0xFFA855F7.toInt(), 0xFFE11D48.toInt(),
    )

    private fun chartCard(): LinearLayout {
        val card = Ui.card(this)
        card.addView(Ui.text(this, "시간대별 활동 지역", 19f, bold = true, color = Ui.INK).apply { setPadding(0, 0, 0, 0) })
        chartSub = Ui.text(this, "", 13f, color = Ui.SUB)
        card.addView(chartSub)
        val seg = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = Ui.dp(this@TripsActivity, 12f).toFloat(); setColor(Ui.color(this@TripsActivity, R.color.neutral))
            }
            val p = Ui.dp(this@TripsActivity, 3f); setPadding(p, p, p, p)
        }
        for (pd in Period.values()) {
            val b = TextView(this).apply {
                text = pd.label; textSize = 15f; gravity = Gravity.CENTER
                val v = Ui.dp(this@TripsActivity, 8f); setPadding(0, v, 0, v)
                setOnClickListener { period = pd; drawChart() }
            }
            periodBtns[pd] = b
            seg.addView(b, LinearLayout.LayoutParams(0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        card.addView(seg)
        card.addView(Ui.gap(this, 10f))
        chart = HourChart(this)
        card.addView(chart)
        legend = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        card.addView(legend)
        return card
    }

    private fun drawChart() {
        if (!::chart.isInitialized) return
        for ((pd, b) in periodBtns) {
            val on = pd == period
            b.setTextColor(Ui.color(this, if (on) Ui.INK else Ui.SUB))
            b.setTypeface(null, if (on) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
            b.background = if (on) android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = Ui.dp(this@TripsActivity, 10f).toFloat(); setColor(Ui.color(this@TripsActivity, R.color.surface))
            } else null
            b.elevation = if (on) Ui.dp(this, 1f).toFloat() else 0f
        }
        val today = TripRepo.startOfToday()
        val day = com.coupangrate.share.core.Retention.DAY_MS
        val (from, to) = when (period) {
            Period.TODAY -> today to Long.MAX_VALUE
            Period.YESTERDAY -> (today - day) to today
            Period.WEEK -> store.weekStartMs() to Long.MAX_VALUE
            Period.DAYS7 -> (today - 6 * day) to Long.MAX_VALUE
        }
        val cal = java.util.Calendar.getInstance()
        val trips = TripRepo.all(this).filter { it.startMs in from until to && !it.canceled }
        val visits = trips.map { t ->
            cal.timeInMillis = t.startMs
            com.coupangrate.share.core.District.Visit(
                cal.get(java.util.Calendar.HOUR_OF_DAY),
                com.coupangrate.share.core.District.of(t.dropAddr) ?: com.coupangrate.share.core.District.of(t.pickupAddr),
                t.fee,
            )
        }
        val sum = com.coupangrate.share.core.District.summarize(visits)
        val colors = HashMap<String, Int>()
        var k = 0
        for (d in sum.districts) colors[d] = when (d) {
            com.coupangrate.share.core.District.OTHER -> 0xFF94A3B8.toInt()
            com.coupangrate.share.core.District.UNKNOWN -> 0xFFCBD5E1.toInt()
            else -> palette[k++ % palette.size]
        }
        chart.set(sum, colors)
        chartSub.text = "${period.label} ${visits.size}건 · 배달 받은 시각 기준, 고객 주소의 구" +
            (if (period == Period.WEEK || period == Period.DAYS7) " (여러 날 합계)" else "")
        legend.removeAllViews()
        if (visits.isEmpty()) return
        legend.addView(Ui.gap(this, 6f))
        for (d in sum.districts) {
            val n = sum.count[d] ?: 0
            val won = sum.fee[d] ?: 0
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                val v = Ui.dp(this@TripsActivity, 4f); setPadding(0, v, 0, v)
            }
            row.addView(android.view.View(this).apply {
                background = android.graphics.drawable.GradientDrawable().apply {
                    cornerRadius = Ui.dp(this@TripsActivity, 4f).toFloat(); setColor(colors[d] ?: Ui.color(this@TripsActivity, Ui.SUB))
                }
            }, LinearLayout.LayoutParams(Ui.dp(this, 14f), Ui.dp(this, 14f)).apply { marginEnd = Ui.dp(this@TripsActivity, 10f) })
            row.addView(Ui.text(this, d, 16f, bold = true, color = Ui.INK).apply { setPadding(0, 0, 0, 0) },
                LinearLayout.LayoutParams(0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            val pct = n * 100 / visits.size
            row.addView(Ui.text(this, "${n}건 ($pct%) · ${TripRepo.won(won)}원", 15f, color = Ui.SUB).apply { setPadding(0, 0, 0, 0) })
            legend.addView(row)
        }
    }

    /** [3일 지난 기록 지우기]: 메모·사진 없는 오래된 기록을 통째로 지운다. */
    private fun purgeDialog() {
        val n = TripRepo.countPurgeable(this, PURGE_DAYS)
        val kept = TripRepo.all(this).count { it.hasNote }
        if (n == 0) {
            toast("지울 기록이 없어요 (${PURGE_DAYS}일 지난, 메모·사진 없는 기록)")
            return
        }
        AlertDialog.Builder(this)
            .setTitle("${PURGE_DAYS}일 지난 기록 ${n}건 지우기")
            .setMessage("${PURGE_DAYS}일(72시간)보다 오래된 배달 기록 중 메모·사진이 없는 ${n}건을 통째로 지워요. " +
                "금액·거리 통계도 같이 사라져요.\n\n메모·사진이 있는 기록 ${kept}건은 남아요.\n\n" +
                "통계를 남기려면 먼저 [CSV 보내기]로 저장해 두세요.")
            .setPositiveButton("지우기") { _, _ ->
                val d = TripRepo.purgeOld(this, PURGE_DAYS)
                toast("기록 ${d}건 지웠어요")
            }
            .setNeutralButton("CSV 먼저 보내기") { _, _ ->
                TripRepo.csvShareIntent(this)?.let { startActivity(it) }
            }
            .setNegativeButton("취소", null)
            .show()
    }

    private fun dayLabel(ms: Long): String {
        val today = TripRepo.startOfToday()
        return when {
            ms >= today -> "오늘 · " + dayFmt.format(Date(ms))
            ms >= today - com.coupangrate.share.core.Retention.DAY_MS -> "어제 · " + dayFmt.format(Date(ms))
            else -> dayFmt.format(Date(ms))
        }
    }

    /** 길게 누르면: 이 주문을 취소로 표시하거나 취소 표시를 뗀다. */
    private fun cancelDialog(t: Trip) {
        val cd = com.coupangrate.share.core.CancelDetector
        val b = AlertDialog.Builder(this).setTitle(t.storeName ?: "이 배달")
        if (t.canceled) {
            b.setMessage("취소 표시를 뗄까요?")
                .setPositiveButton("취소 표시 떼기") { _, _ -> TripRepo.setCanceled(this, t.id, false, null) }
        } else {
            b.setItems(arrayOf("취소됨: " + cd.REASON_COOKING, "취소됨: " + cd.REASON_OTHER)) { _, i ->
                TripRepo.setCanceled(this, t.id, true, if (i == 0) cd.REASON_COOKING else cd.REASON_OTHER)
                toast("취소로 표시했어요 (수락률 영향 없음)")
            }
        }
        b.setNegativeButton("닫기", null).show()
    }

    private fun edit(t: Trip) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val p = Ui.dp(this@TripsActivity, 20f)
            setPadding(p, p / 2, p, 0)
        }
        fun field(label: String, v: String, decimal: Boolean): EditText {
            box.addView(Ui.text(this, label, 17f))
            return Ui.number(this, v, decimal).also {
                if (!decimal) it.inputType = InputType.TYPE_CLASS_NUMBER
                box.addView(it)
            }
        }
        val fee = field("금액 (원)", t.fee?.toString() ?: "", false)
        val ckm = field("쿠팡 거리 (km)", t.coupangKm?.let { TripRepo.km(it) } ?: "", true)
        val rkm = field("실제 거리 (km)", TripRepo.km(t.realKm), true)
        val b = AlertDialog.Builder(this)
            .setTitle("기록 고치기")
            .setView(box)
            .setPositiveButton("저장") { _, _ ->
                TripRepo.update(this, t.copy(
                    fee = fee.text.toString().replace(",", "").trim().toIntOrNull(),
                    coupangKm = ckm.text.toString().replace(',', '.').trim().toDoubleOrNull(),
                    realKm = rkm.text.toString().replace(',', '.').trim().toDoubleOrNull() ?: t.realKm,
                ))
                toast("고쳤어요")
            }
            .setNeutralButton("지우기") { _, _ ->
                AlertDialog.Builder(this)
                    .setMessage(if (t.hasNote) "이 기록을 지울까요?\n메모·사진도 같이 지워져요." else "이 기록을 지울까요?")
                    .setPositiveButton("지우기") { _, _ ->
                        TripRepo.delete(this, t.id); LocationService.sync(this); toast("지웠어요")
                    }
                    .setNegativeButton("취소", null)
                    .show()
            }
            .setNegativeButton("취소", null)
        if (t.open) b.setTitle("기록 고치기 (진행 중 — 거리는 끝날 때 다시 계산돼요)")
        b.show()
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
}

internal fun summarizeToday(all: List<Trip>): TodayDeliveries {
    val today = all.filter { it.startMs >= TripRepo.startOfToday() }
    val (cancelled, counted) = today.partition { it.canceled }
    return TodayDeliveries(counted.size, counted.sumOf { it.fee ?: 0 }, cancelled, TripRepo.units(today), today.any { it.open })
}

internal data class TodayDeliveries(
    val orders: Int,
    val fee: Int,
    val cancelled: List<Trip>,
    val units: List<TripRepo.Leg>,
    val open: Boolean,
) {
    val coupangKm get() = units.sumOf { it.coupangKm ?: 0.0 }
    val realKm get() = units.sumOf { it.realKm }
}
