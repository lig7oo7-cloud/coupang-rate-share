package com.coupangrate.share

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.Toast

/** 설정 탭 맨 위: 자동 세기 준비(접근성·배터리·위치)와 점검. 예전 홈 화면에 있던 것. */
class SetupSection(private val act: Activity, private val store: Store) {
    fun build(s: LinearLayout) {
        s.removeAllViews()
        s.addView(Ui.text(act, "자동으로 세기 준비", 22f, bold = true))
        val on = Health.settingsOn(act)
        if (on && !Health.connected()) {
            // 삼성: 절전·초절전 뒤에 설정은 켜져 있는데 서비스가 끊긴 상태가 흔하다.
            s.addView(Ui.text(act,
                "⚠ 접근성은 켜져 있는데 세기가 멈췄어요." + "\n" +
                    "[바로 가기]를 누르고 '배달 수락률' 스위치를 한 번 껐다가 다시 켜 주세요.", 19f, color = Ui.RED))
            s.addView(Ui.button(act, "바로 가기", Ui.BLUE) { Health.openAccessibility(act, detail = true) })
        } else if (on) {
            s.addView(Ui.text(act, "✅ 접근성 켜져 있고 세기 서비스 작동 중", 19f, color = Ui.GREEN))
        } else {
            s.addView(Ui.text(act,
                "⚠ 접근성이 꺼졌어요. (초절전 모드를 켜면 폰이 꺼 버리기도 해요)", 19f, color = Ui.RED))
            s.addView(Ui.button(act, "접근성 켜러 가기", Ui.BLUE) { Health.openAccessibility(act, detail = true) })
            s.addView(Ui.gap(act, 8f))
            s.addView(Ui.text(act,
                "아래 순서대로 한 번만 해 주세요.\n\n" +
                    "1단계. [접근성 켜러 가기]를 누르세요.\n" +
                    "2단계. 스위치가 바로 보이면 켜세요. 목록이 나오면 '설치된 앱' → '배달 수락률' → 스위치를 켜세요.\n" +
                    "3단계. '허용'을 누르세요.", 19f))
            if (Build.VERSION.SDK_INT >= 33) {
                s.addView(Ui.gap(act, 8f))
                s.addView(Ui.text(act,
                    "스위치가 회색으로 눌리지 않으면 ('제한된 설정'):\n" +
                        "[앱 정보 열기] → 오른쪽 위 ⋮ 점 세 개 → '제한된 설정 허용' → 다시 1단계부터.", 17f, color = Ui.RED))
                s.addView(Ui.button(act, "앱 정보 열기", Ui.GRAY, 18f) {
                    act.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:${act.packageName}")))
                })
            }
        }
        s.addView(Ui.gap(act, 8f))
        s.addView(Ui.text(act,
            "떠 있는 표시: 끌어서 옮기고, 한 번 누르면 작게/크게, ↶ 누르면 마지막 1건 되돌리기.", 16f, color = Ui.GRAY))

        // 배터리: 폰이 세기 서비스를 재우지 않게
        s.addView(Ui.gap(act, 18f))
        s.addView(Ui.text(act, "배터리 제한 풀기", 22f, bold = true))
        if (Health.batteryUnrestricted(act)) {
            s.addView(Ui.text(act, "✅ 배터리 '제한 없음' 이에요.", 19f, color = Ui.GREEN))
        } else {
            s.addView(Ui.text(act,
                "⚠ 폰이 이 앱을 재울 수 있어요. [배터리 제한 풀기]를 누르고 '허용'을 누르세요." + "\n" +
                    "창이 안 뜨면 [앱 정보 → 배터리] → '제한 없음'을 고르세요.", 18f, color = Ui.RED))
            s.addView(Ui.button(act, "배터리 제한 풀기", Ui.BLUE) { Health.requestUnrestricted(act) })
        }
        s.addView(Ui.gap(act, 8f))
        s.addView(Ui.button(act, "앱 정보 → 배터리", Ui.GRAY, 18f) { Health.openAppInfo(act) })
        if (Health.powerSave(act)) {
            s.addView(Ui.text(act,
                "⚠ 지금 절전 모드가 켜져 있어요. 초절전 모드에서는 자동 세기가 꺼질 수 있어요.", 17f, color = Ui.RED))
        }
        s.addView(Ui.gap(act, 8f))
        s.addView(Ui.button(act, "기록 공유하기 (진단 + 화면 배우기)", Ui.GRAY, 18f) {
            DiagLog.confirmAndShare(act)
        })

        // 실제 거리 재기 (위치 권한)
        s.addView(Ui.gap(act, 18f))
        s.addView(Ui.text(act, "실제 달린 거리 재기", 22f, bold = true))
        when {
            !LocationService.hasLocation(act) -> {
                s.addView(Ui.text(act,
                    "[위치 허용]을 누르고 '앱 사용 중에만 허용'을 고르세요.\n(알림 허용을 물으면 '허용'도 눌러 주세요)", 19f))
                s.addView(Ui.button(act, "위치 허용", Ui.BLUE) { askLocation() })
            }
            !LocationService.hasBackground(act) -> {
                s.addView(Ui.text(act,
                    "한 단계 더: 쿠팡 앱을 보고 있을 때도 거리를 재려면 '항상 허용'이 필요해요.\n" +
                        "[항상 허용 켜기] → 나오는 화면에서 '항상 허용'을 고르고 뒤로 오세요.\n" +
                        "안 되면 [앱 정보 열기] → 권한 → 위치 → '항상 허용'.", 18f))
                s.addView(Ui.button(act, "항상 허용 켜기", Ui.BLUE) {
                    if (Build.VERSION.SDK_INT >= 29)
                        act.requestPermissions(arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION), 2)
                })
                s.addView(Ui.gap(act, 8f))
                s.addView(Ui.button(act, "앱 정보 열기", Ui.GRAY, 18f) {
                    act.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:${act.packageName}")))
                })
            }
            else -> s.addView(Ui.text(act,
                "✅ 위치 권한 켜짐. 콜을 수락하면 거리를 재기 시작하고, 쿠팡에서 '배달 완료'를 누르거나 " +
                    "떠 있는 표시의 [완료]를 누르면 멈춰요.", 18f, color = Ui.GREEN))
        }
        LocationService.lastError?.let { s.addView(Ui.text(act, "⚠ $it", 17f, color = Ui.RED)) }
        s.addView(CheckBox(act).apply {
            minimumHeight = Ui.size(context, R.dimen.touch_target)
            text = "다음 콜을 수락해도 앞 배달을 끝내지 않기 (추천: 배달 완료 화면으로 하나씩 끝남)"
            textSize = 17f
            isChecked = store.bundleMode
            setOnCheckedChangeListener { _, c -> store.bundleMode = c }
        })
    }

    /** 자동 세기가 어느 단계에서 막히는지 한눈에 보여 준다. */
    fun addDiagnosis(s: LinearLayout) {
        s.addView(Ui.text(act, "자동 세기 점검 (쿠팡 콜 한 번 받은 뒤 보세요)", 19f, bold = true))
        val running = Health.connected()
        val lines = listOf(
            (if (running) "✅" else "❌") + " 1. 세기 서비스 " +
                (if (running) "작동 중" else "멈춰 있음 → 접근성에서 스위치를 껐다가 다시 켜 주세요") +
                (store.diag(Store.D_CONNECTED)?.let { " ($it)" } ?: ""),
            mark(Store.D_SCREEN) + " 2. 쿠팡 화면 읽음: " + (store.diag(Store.D_SCREEN) ?: "아직 없음"),
            mark(Store.D_OFFER) + " 3. 콜 화면 알아봄: " + (store.diag(Store.D_OFFER) ?: "아직 없음"),
            mark(Store.D_CLICK) + " 4. 누른 버튼 글자: " + (store.diag(Store.D_CLICK) ?: "아직 없음"),
            mark(Store.D_RESULT) + " 5. 판정: " + (store.diag(Store.D_RESULT) ?: "아직 없음"),
        )
        lines.forEach { s.addView(Ui.text(act, it, 15f)) }
        val other = store.diag(Store.D_OTHER_PKG)
        if (store.diag(Store.D_SCREEN) == null && other != null) {
            val pkg = other.substringAfterLast(' ')
            s.addView(Ui.text(act,
                "⚠ 지금 고른 앱(${store.targetPackage})이 아니라 다른 쿠팡 앱($pkg)을 봤어요. " +
                    "배달 앱이 이것이면 아래 버튼을 누르세요.", 16f, color = Ui.RED))
            s.addView(Ui.button(act, "이 앱을 읽도록 바꾸기", Ui.BLUE, 18f) {
                store.targetPackage = pkg
                Toast.makeText(act, "바꿨어요. 콜을 한 번 더 받아 보세요", Toast.LENGTH_SHORT).show()
            })
        }
    }

    private fun mark(key: String) = if (store.diag(key) == null) "⬜" else "✅"

    private fun askLocation() {
        val list = mutableListOf(
            Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION,
        )
        if (Build.VERSION.SDK_INT >= 33) list += Manifest.permission.POST_NOTIFICATIONS
        act.requestPermissions(list.toTypedArray(), 1)
    }

}
