package com.coupangrate.share

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** 배달 한 건. 거리는 km, 금액은 원. */
data class Trip(
    val id: Long,
    val startMs: Long,
    val endMs: Long? = null,
    val fee: Int? = null,
    val coupangKm: Double? = null,
    val pickupKm: Double? = null,
    val dropKm: Double? = null,
    val realKm: Double = 0.0,
    val points: Int = 0,
    val storeName: String? = null,
    val pickupAddr: String? = null,
    val dropAddr: String? = null,
    val orderNo: String? = null,
    /** 묶음(멀티) 콜이면 같은 묶음끼리 같은 번호. 묶음 전체 금액·쿠팡거리·건수. */
    val bundleId: Long? = null,
    val bundleSize: Int? = null,
    val bundleFee: Int? = null,
    val bundleKm: Double? = null,
    /** 어떻게 끝났는지 (완료 화면 / 대기 화면으로 돌아옴 / 직접 [완료] …). */
    val endReason: String? = null,
    /** 수락한 뒤 취소된 주문 (수락률에는 수락 그대로, 금액 합계에서는 뺀다). */
    val canceled: Boolean = false,
    /** 픽업했는지 ("고객님께 배달중" 화면을 본 주문). 픽업한 주문은 자동 취소하지 않는다. */
    val pickedUp: Boolean = false,
    val cancelReason: String? = null,
    val cancelMs: Long? = null,
    /** 직접 적은 메모 (예: 순서 바꿔 먼저 간 집, 사진을 쿠팡에 못 올림). */
    val memo: String? = null,
    /** 이 배달에 붙인 사진 파일 이름들 (filesDir/photos/<id>/ 아래). */
    val photos: List<String> = emptyList(),
) {
    val open get() = endMs == null
    /** 메모나 사진이 있으면 [3일 지난 기록 지우기]에서 지우지 않는다. */
    val hasNote get() = !memo.isNullOrBlank() || photos.isNotEmpty()
}

/** GPS 점 하나. */
data class GeoPoint(val lat: Double, val lon: Double, val accuracyM: Float, val timeMs: Long)

/**
 * 배달 기록 저장소. 기록은 trips.json, 진행 중 배달의 GPS 점은 points/<id>.txt 에 둔다.
 * 바뀔 때마다 prefs 의 "trips_version" 을 올려서 화면과 떠 있는 표시가 다시 그리게 한다.
 */
object TripRepo {
    const val K_VERSION = "trips_version"
    /** 너무 오래 열린 기록은 자동 마감 (깜빡 잊었을 때). */
    private const val MAX_OPEN_MS = 3 * 60 * 60 * 1000L

    private var cache: MutableList<Trip>? = null
    private val pointCache = HashMap<Long, MutableList<GeoPoint>>()

    private fun file(ctx: Context) = File(ctx.filesDir, "trips.json")
    private fun pointFile(ctx: Context, id: Long) =
        File(File(ctx.filesDir, "points").apply { mkdirs() }, "$id.txt")

    @Synchronized
    fun all(ctx: Context): List<Trip> = load(ctx).toList()

    @Synchronized
    fun openTrips(ctx: Context): List<Trip> = load(ctx).filter { it.open }

    private fun load(ctx: Context): MutableList<Trip> {
        cache?.let { return it }
        val list = mutableListOf<Trip>()
        runCatching {
            val arr = JSONArray(file(ctx).readText())
            for (i in 0 until arr.length()) list += fromJson(arr.getJSONObject(i))
        }
        cache = list
        return list
    }

    private fun save(ctx: Context) {
        val arr = JSONArray()
        load(ctx).forEach { arr.put(toJson(it)) }
        val f = file(ctx)
        val tmp = File(f.path + ".tmp")
        tmp.writeText(arr.toString())
        tmp.renameTo(f)
        val p = Store(ctx).prefs
        p.edit().putLong(K_VERSION, p.getLong(K_VERSION, 0) + 1).apply()
    }

    /** 수락한 콜로 새 기록을 연다. closePrevious 면 열린 기록은 먼저 마감한다. */
    @Synchronized
    fun start(ctx: Context, offer: OfferSnapshot?, closePrevious: Boolean, now: Long = System.currentTimeMillis()): Trip {
        val list = load(ctx)
        if (closePrevious) closeAllLocked(ctx, now, "다음 콜 수락")
        val bundle = offer?.bundle
        if (bundle != null && bundle.size >= 2) {
            // 묶음 콜: 주문마다 한 건씩. 같은 묶음 번호로 묶고, 쿠팡 거리·합계 금액은 묶음에 둔다.
            val made = bundle.mapIndexed { k, b ->
                Trip(
                    id = now + k, startMs = now, fee = b.fee, coupangKm = null, storeName = b.store,
                    bundleId = now, bundleSize = bundle.size, bundleFee = offer.fee, bundleKm = offer.distanceKm,
                )
            }
            made.forEach { list += it; pointCache[it.id] = mutableListOf() }
            save(ctx)
            return made.first()
        }
        val t = Trip(
            id = now, startMs = now,
            fee = offer?.fee, coupangKm = offer?.distanceKm,
            pickupKm = offer?.pickupKm, dropKm = offer?.dropKm,
            storeName = offer?.storeName, pickupAddr = offer?.pickupAddr, dropAddr = offer?.dropAddr,
            orderNo = offer?.orderNo,
        )
        list += t
        pointCache[t.id] = mutableListOf()
        save(ctx)
        return t
    }

    /** 진행 중인 모든 기록에 GPS 점을 더한다 (묶음 배달이면 겹친 길은 각각 들어간다). */
    @Synchronized
    fun addPoint(ctx: Context, p: GeoPoint) {
        val list = load(ctx)
        var changed = false
        for (i in list.indices) {
            val t = list[i]
            if (!t.open) continue
            if (p.timeMs - t.startMs > MAX_OPEN_MS) {
                list[i] = finish(ctx, t, t.startMs + MAX_OPEN_MS, "3시간 넘음"); changed = true; continue
            }
            val pts = points(ctx, t.id)
            pts += p
            pointFile(ctx, t.id).appendText("${p.lat},${p.lon},${p.accuracyM},${p.timeMs}\n")
            list[i] = t.copy(realKm = CoreBridge.drivenKm(pts), points = pts.size)
            changed = true
        }
        if (changed) save(ctx)
    }

    private fun points(ctx: Context, id: Long): MutableList<GeoPoint> =
        pointCache.getOrPut(id) {
            val f = pointFile(ctx, id)
            if (!f.exists()) mutableListOf() else f.readLines().mapNotNull { line ->
                val s = line.split(',')
                if (s.size < 4) null else runCatching {
                    GeoPoint(s[0].toDouble(), s[1].toDouble(), s[2].toFloat(), s[3].toLong())
                }.getOrNull()
            }.toMutableList()
        }

    private fun finish(ctx: Context, t: Trip, endMs: Long, reason: String): Trip {
        val pts = points(ctx, t.id)
        pointCache.remove(t.id)
        pointFile(ctx, t.id).delete()
        return t.copy(endMs = endMs, realKm = CoreBridge.drivenKm(pts), points = pts.size, endReason = reason)
    }

    /** 가장 먼저 시작한 진행 중 기록 하나를 마감한다. */
    @Synchronized
    fun closeOldest(ctx: Context, now: Long = System.currentTimeMillis(), reason: String = "직접 [완료]"): Trip? {
        val list = load(ctx)
        val i = list.indexOfFirst { it.open }
        if (i < 0) return null
        list[i] = finish(ctx, list[i], now, reason)
        save(ctx)
        return list[i]
    }

    /**
     * [3일 지난 기록 지우기] 버튼: days 일보다 오래된 끝난 기록 중 메모·사진이 없는 것을 통째로 지운다.
     * 묶음은 한 건이라도 메모·사진이 있으면 묶음 전체를 남긴다. 지운 건수.
     */
    @Synchronized
    fun purgeOld(ctx: Context, days: Int = 3, now: Long = System.currentTimeMillis()): Int {
        val list = load(ctx)
        val ids = com.coupangrate.share.core.Retention.purgeIds(list.map {
            com.coupangrate.share.core.Retention.Item(it.id, it.bundleId, it.startMs, it.open, it.hasNote)
        }, now, days)
        if (ids.isEmpty()) return 0
        list.removeAll { it.id in ids }
        ids.forEach { pointCache.remove(it); pointFile(ctx, it).delete(); photoDir(ctx, it).deleteRecursively() }
        save(ctx)
        return ids.size
    }

    /** 지울 수 있는 건수만 센다 (확인 창에 보여 주려고). */
    @Synchronized
    fun countPurgeable(ctx: Context, days: Int = 3, now: Long = System.currentTimeMillis()): Int =
        com.coupangrate.share.core.Retention.purgeIds(load(ctx).map {
            com.coupangrate.share.core.Retention.Item(it.id, it.bundleId, it.startMs, it.open, it.hasNote)
        }, now, days).size

    fun photoDir(ctx: Context, id: Long) = File(File(ctx.filesDir, "photos"), id.toString())
    fun photoFile(ctx: Context, id: Long, name: String) = File(photoDir(ctx, id), name)

    /** 새 사진 파일 자리 (아직 기록에는 안 붙음). */
    fun newPhotoFile(ctx: Context, id: Long, now: Long = System.currentTimeMillis()): File =
        File(photoDir(ctx, id).apply { mkdirs() }, "$now.jpg")

    @Synchronized
    fun setMemo(ctx: Context, id: Long, memo: String?) {
        val list = load(ctx)
        val i = list.indexOfFirst { it.id == id }
        if (i < 0) return
        list[i] = list[i].copy(memo = memo?.trim()?.ifEmpty { null })
        save(ctx)
    }

    /** 사진 파일을 기록에 붙인다 (파일은 이미 photoDir 에 있어야 함). */
    @Synchronized
    fun addPhoto(ctx: Context, id: Long, name: String): Boolean {
        val list = load(ctx)
        val i = list.indexOfFirst { it.id == id }
        if (i < 0 || !photoFile(ctx, id, name).exists()) return false
        if (name in list[i].photos) return true
        list[i] = list[i].copy(photos = list[i].photos + name)
        save(ctx)
        return true
    }

    @Synchronized
    fun removePhoto(ctx: Context, id: Long, name: String) {
        val list = load(ctx)
        val i = list.indexOfFirst { it.id == id }
        if (i < 0) return
        photoFile(ctx, id, name).delete()
        list[i] = list[i].copy(photos = list[i].photos - name)
        save(ctx)
    }

    /** 가게 이름이 같은 진행 중 배달을 마감한다 (없으면 가장 오래된 것). */
    @Synchronized
    fun closeByStore(ctx: Context, storeName: String, now: Long = System.currentTimeMillis()): Trip? {
        val list = load(ctx)
        val i = list.indexOfFirst { it.open && it.storeName != null &&
            (it.storeName == storeName || it.storeName.contains(storeName) || storeName.contains(it.storeName)) }
            .takeIf { it >= 0 } ?: list.indexOfFirst { it.open }
        if (i < 0) return null
        list[i] = finish(ctx, list[i], now, "완료 화면")
        save(ctx)
        return list[i]
    }

    /**
     * 주문 취소로 표시하고 (열려 있으면) 마감한다. orderNo 가 있으면 그 주문, 없으면 가장 최근 진행 중 배달.
     * 취소된 주문을 돌려준다.
     */
    @Synchronized
    fun cancel(ctx: Context, orderNo: String?, reason: String, now: Long = System.currentTimeMillis(),
               auto: Boolean = false): Trip? {
        val list = load(ctx)
        var i = if (orderNo != null) list.indexOfLast { it.orderNo == orderNo && !it.canceled } else -1
        if (i < 0) i = list.indexOfLast { it.open }
        if (i < 0) return null
        // 자동 취소는 픽업 전 주문에만 (픽업하면 취소가 안 되는 것이 쿠팡 규칙).
        if (auto && (list[i].pickedUp || !list[i].open)) return null
        var t = list[i]
        if (t.open) t = finish(ctx, t, now, "취소: $reason")
        t = t.copy(canceled = true, cancelReason = reason, cancelMs = now)
        list[i] = t
        save(ctx)
        return t
    }

    /** 이 주문번호의 진행 중 배달을 '픽업함'으로 표시한다. */
    @Synchronized
    fun markPickedUp(ctx: Context, orderNo: String): Boolean {
        val list = load(ctx)
        val i = list.indexOfLast { it.open && it.orderNo == orderNo && !it.pickedUp }
        if (i < 0) return false
        list[i] = list[i].copy(pickedUp = true)
        save(ctx)
        return true
    }

    /** 배달 기록 화면에서 취소 표시를 붙이거나 뗀다. */
    @Synchronized
    fun setCanceled(ctx: Context, id: Long, canceled: Boolean, reason: String?, now: Long = System.currentTimeMillis()) {
        val list = load(ctx)
        val i = list.indexOfFirst { it.id == id }
        if (i < 0) return
        list[i] = list[i].copy(canceled = canceled, cancelReason = if (canceled) reason else null,
            cancelMs = if (canceled) (list[i].cancelMs ?: now) else null)
        save(ctx)
    }

    @Synchronized
    fun closeAll(ctx: Context, now: Long = System.currentTimeMillis(), reason: String = "앱 종료"): Int {
        val n = load(ctx).count { it.open }
        if (closeAllLocked(ctx, now, reason)) save(ctx)
        return n
    }

    private fun closeAllLocked(ctx: Context, now: Long, reason: String): Boolean {
        val list = load(ctx)
        var any = false
        for (i in list.indices) if (list[i].open) { list[i] = finish(ctx, list[i], now, reason); any = true }
        return any
    }

    @Synchronized
    fun update(ctx: Context, t: Trip) {
        val list = load(ctx)
        val i = list.indexOfFirst { it.id == t.id }
        if (i >= 0) { list[i] = t; save(ctx) }
    }

    @Synchronized
    fun delete(ctx: Context, id: Long) {
        val list = load(ctx)
        if (list.removeAll { it.id == id }) {
            pointCache.remove(id); pointFile(ctx, id).delete(); photoDir(ctx, id).deleteRecursively(); save(ctx)
        }
    }

    fun startOfToday(now: Long = System.currentTimeMillis()): Long =
        Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    private fun toJson(t: Trip) = JSONObject().apply {
        put("id", t.id); put("start", t.startMs)
        t.endMs?.let { put("end", it) }
        t.fee?.let { put("fee", it) }
        t.coupangKm?.let { put("ckm", it) }
        t.pickupKm?.let { put("pkm", it) }
        t.dropKm?.let { put("dkm", it) }
        put("rkm", t.realKm); put("pts", t.points)
        t.storeName?.let { put("store", it) }
        t.pickupAddr?.let { put("paddr", it) }
        t.dropAddr?.let { put("daddr", it) }
        t.orderNo?.let { put("order", it) }
        t.bundleId?.let { put("bid", it) }
        t.bundleSize?.let { put("bn", it) }
        t.bundleFee?.let { put("bfee", it) }
        t.bundleKm?.let { put("bkm", it) }
        t.endReason?.let { put("why", it) }
        if (t.canceled) put("cxl", true)
        if (t.pickedUp) put("picked", true)
        t.cancelReason?.let { put("cxlwhy", it) }
        t.cancelMs?.let { put("cxlms", it) }
        t.memo?.let { put("memo", it) }
        if (t.photos.isNotEmpty()) put("photos", JSONArray(t.photos))
    }

    private fun fromJson(o: JSONObject) = Trip(
        id = o.getLong("id"), startMs = o.getLong("start"),
        endMs = if (o.has("end")) o.getLong("end") else null,
        fee = if (o.has("fee")) o.getInt("fee") else null,
        coupangKm = if (o.has("ckm")) o.getDouble("ckm") else null,
        pickupKm = if (o.has("pkm")) o.getDouble("pkm") else null,
        dropKm = if (o.has("dkm")) o.getDouble("dkm") else null,
        realKm = o.optDouble("rkm", 0.0), points = o.optInt("pts", 0),
        storeName = o.optString("store").ifEmpty { null },
        pickupAddr = o.optString("paddr").ifEmpty { null },
        dropAddr = o.optString("daddr").ifEmpty { null },
        orderNo = o.optString("order").ifEmpty { null },
        bundleId = if (o.has("bid")) o.getLong("bid") else null,
        bundleSize = if (o.has("bn")) o.getInt("bn") else null,
        bundleFee = if (o.has("bfee")) o.getInt("bfee") else null,
        bundleKm = if (o.has("bkm")) o.getDouble("bkm") else null,
        endReason = o.optString("why").ifEmpty { null },
        canceled = o.optBoolean("cxl", false),
        pickedUp = o.optBoolean("picked", false),
        cancelReason = o.optString("cxlwhy").ifEmpty { null },
        cancelMs = if (o.has("cxlms")) o.getLong("cxlms") else null,
        memo = o.optString("memo").ifEmpty { null },
        photos = o.optJSONArray("photos")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList(),
    )

    /**
     * 배달 중 화면에서 읽은 가게 이름·주소를 가장 최근 진행 중 배달에 채운다 (비어 있는 칸만).
     * 다음 콜을 받으면 쿠팡에서 앞 주소를 다시 볼 수 없어서 읽히는 대로 저장해 둔다.
     */
    @Synchronized
    fun fillAddress(ctx: Context, store: String?, pickup: String?, drop: String?, orderNo: String? = null,
                    codesOnScreen: Int = if (orderNo != null) 1 else 0): Boolean {
        val list = load(ctx)
        // 배달목록 전체 화면(주문번호가 여러 개)은 어느 배달 것인지 알 수 없어 쓰지 않는다.
        if (codesOnScreen >= 2) return false
        // 묶음: 주문번호가 아직 없는 진행 중 배달 중 가게 이름이 같은 것에 넣는다.
        if (orderNo != null && store != null && list.none { it.open && it.orderNo == orderNo }) {
            val k = list.indexOfFirst { it.open && it.orderNo == null && it.storeName != null && sameStore(it.storeName, store) }
            if (k >= 0) {
                val t0 = list[k]
                list[k] = t0.copy(orderNo = orderNo, pickupAddr = t0.pickupAddr ?: pickup, dropAddr = t0.dropAddr ?: drop)
                save(ctx); return true
            }
        }
        // 묶음인데 어느 주문인지 모르면 넣지 않는다 (엉뚱한 주문에 주소가 들어가지 않게).
        if (orderNo == null && list.count { it.open && it.bundleId != null } > 1) return false
        // 이미 다른 진행 중 배달에 저장된 주문번호면 그 배달 화면이므로 새 배달에 넣지 않는다.
        if (orderNo != null && list.any { it.open && it.orderNo == orderNo }) {
            val j = list.indexOfLast { it.open && it.orderNo == orderNo }
            val t0 = list[j]
            val n0 = t0.copy(storeName = t0.storeName ?: store, pickupAddr = t0.pickupAddr ?: pickup,
                dropAddr = t0.dropAddr ?: drop)
            if (n0 == t0) return false
            list[j] = n0; save(ctx); return true
        }
        val i = list.indexOfLast { it.open }
        if (i < 0) return false
        val t = list[i]
        val n = t.copy(
            storeName = t.storeName ?: store,
            pickupAddr = t.pickupAddr ?: pickup,
            dropAddr = t.dropAddr ?: drop,
            orderNo = t.orderNo ?: orderNo,
        )
        if (n == t) return false
        list[i] = n
        save(ctx)
        return true
    }

    private fun sameStore(a: String, b: String): Boolean {
        val x = a.replace(" ", ""); val y = b.replace(" ", "")
        return x == y || x.contains(y) || y.contains(x)
    }

    /** 계산 단위: 묶음은 한 덩어리(합계 금액, 묶음 쿠팡거리, 묶음 실제거리), 나머지는 건마다. */
    data class Leg(val fee: Int?, val coupangKm: Double?, val realKm: Double)

    fun units(trips: List<Trip>): List<Leg> =
        trips.groupBy { it.bundleId ?: -it.id }.values.map { g ->
            val f = g.first()
            // 취소된 주문의 금액은 합계에서 뺀다 (거리는 실제로 달렸으니 남긴다).
            if (f.bundleId == null) Leg(if (f.canceled) null else f.fee, f.coupangKm, f.realKm)
            else Leg(g.filter { !it.canceled }.mapNotNull { it.fee }.takeIf { it.isNotEmpty() }?.sum()
                ?: (if (g.any { it.canceled }) null else f.bundleFee), f.bundleKm, bundleRealKm(g))
        }

    /** 묶음별 실제 거리: 묶음의 주문들은 같은 길을 함께 달리므로 가장 긴 값(=묶음 전체)을 묶음 거리로 본다. */
    fun bundleRealKm(trips: List<Trip>): Double = trips.maxOfOrNull { it.realKm } ?: 0.0

    fun csvShareIntent(ctx: Context): Intent? {
        val list = all(ctx)
        if (list.isEmpty()) return null
        val f = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.KOREA)
        val sb = StringBuilder("﻿시작,끝,금액(원),쿠팡거리(km),실제거리(km),차이(km),차이(%),원/km(쿠팡),원/km(실제),가게,픽업 주소,배달 주소,주문번호,묶음,메모,사진(장)\n")
        for (t in list.sortedBy { it.startMs }) {
            val d = CoreBridge.diff(t.coupangKm, t.realKm)
            sb.append(listOf(
                f.format(Date(t.startMs)), t.endMs?.let { f.format(Date(it)) } ?: "진행 중",
                t.fee?.toString() ?: "", t.coupangKm?.let { km(it) } ?: "", km(t.realKm),
                d?.first?.let { km(it) } ?: "", d?.second?.let { String.format(Locale.US, "%.0f", it) } ?: "",
                CoreBridge.wonPerKm(t.fee, t.coupangKm)?.toString() ?: "",
                CoreBridge.wonPerKm(t.fee, t.realKm)?.toString() ?: "",
                csv(t.storeName), csv(t.pickupAddr), csv(t.dropAddr), csv(t.orderNo),
                t.bundleId?.let { csv("묶음 ${t.bundleSize}건 합계 ${t.bundleFee ?: ""}원 ${t.bundleKm?.let { k -> km(k) } ?: ""}km") } ?: "",
                csv(t.memo), t.photos.size.toString(),
            ).joinToString(",")).append('\n')
        }
        val dir = File(ctx.cacheDir, "share").apply { mkdirs() }
        val out = File(dir, "배달기록-" + SimpleDateFormat("yyyyMMdd-HHmm", Locale.KOREA).format(Date()) + ".csv")
        dir.listFiles()?.forEach { if (it.name.endsWith(".csv")) it.delete() }
        out.writeText(sb.toString())
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", out)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "배달 기록")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(send, "배달 기록 공유하기")
    }

    private fun csv(s: String?): String =
        if (s == null) "" else "\"" + s.replace("\"", "\"\"") + "\""

    fun km(v: Double): String = String.format(Locale.US, "%.1f", v)
    fun won(v: Int): String = String.format(Locale.KOREA, "%,d", v)
}

/** 콜 화면에서 읽은 값 (OfferParser 결과를 앱 안에서 쓰는 모양). */
data class OfferSnapshot(
    val fee: Int?,
    val distanceKm: Double?,
    val pickupKm: Double?,
    val dropKm: Double?,
    val rawFee: String?,
    val rawDist: String?,
    val timeMs: Long,
    val storeName: String? = null,
    val pickupAddr: String? = null,
    val dropAddr: String? = null,
    val orderNo: String? = null,
    /** 묶음 콜이면 주문 목록 (2건 이상). */
    val bundle: List<com.coupangrate.share.core.BundleOrder>? = null,
)
