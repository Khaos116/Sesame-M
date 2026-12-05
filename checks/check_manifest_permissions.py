"""Cheap static guard: any android.permission.* referenced by Java/Kotlin source that requires a
manifest <uses-permission> declaration must actually have one, so requesting it doesn't crash.
Currently only checks REQUEST_IGNORE_BATTERY_OPTIMIZATIONS (the one that has actually broken),
not a general permission scanner.
"""
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
manifest = (ROOT / "app/src/main/AndroidManifest.xml").read_text(encoding="utf-8")
permission_util = (ROOT / "app/src/main/java/io/github/aw1y2z/sesame/util/PermissionUtil.java").read_text(encoding="utf-8")

assert "ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS" in permission_util, \
    "PermissionUtil no longer requests battery-optimization exemption; check is stale"
assert 'android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS" />' in manifest, \
    "AndroidManifest.xml is missing REQUEST_IGNORE_BATTERY_OPTIMIZATIONS — " \
    "requesting it without this declaration throws SecurityException/crashes on the settings button"
# WebDAV 是模块 App 进程里唯一发网络请求的功能：733c40f0 删它时顺手删掉了 INTERNET，
# 恢复功能时必须一起加回来，否则 OkHttp 每次都是 SocketException: socket failed: EPERM。
webdav = ROOT / "app/src/main/java/io/github/aw1y2z/sesame/util/WebDavBackup.java"
if webdav.is_file():
    assert 'android.permission.INTERNET" />' in manifest,         "WebDavBackup.java 存在却没声明 INTERNET —— WebDAV 的每个请求都会 EPERM 失败"
    # 「允许 HTTP」开关要真能用：API 28+ 默认禁明文流量
    assert "allowHttp" in webdav.read_text(encoding="utf-8")
    assert 'android:usesCleartextTraffic="true"' in manifest,         "WebDAV 提供了「允许 HTTP」开关，但清单禁止明文流量，勾了也连不上"
    print("PASS: WebDAV 的 INTERNET 与明文流量声明齐全")

print("PASS: battery-optimization permission declared for the code that requests it")
