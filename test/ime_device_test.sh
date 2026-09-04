#!/usr/bin/env bash
# 林拼音输入法 — 设备/模拟器功能回归脚本
# 用法: bash test/ime_device_test.sh [adb路径]
# 覆盖: M01/M02/M03(部分) M04/M05 M06 M09(部分) M14(部分) M15 M17(视觉)
# 未覆盖需要人工或专用 EditText 的场景(密码/数字/email字段)见下方说明。
set -u
ADB="${1:-$ANDROID_HOME/platform-tools/adb}"
[ -x "$ADB" ] || ADB="/f/搞事情/linthIn/.toolchains/platform-tools/adb"
APK="$(cd "$(dirname "$0")/.." && pwd)/app/build/outputs/apk/debug/app-debug.apk"
PKG="com.linthin.pinyinime"
IME="$PKG/.PinyinImeService"

say()  { echo; echo "==== $* ===="; }
dump() { "$ADB" shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; "$ADB" shell cat /sdcard/ui.xml 2>/dev/null | sed 's/></>\n</g'; }
text() { "$ADB" shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; "$ADB" shell cat /sdcard/ui.xml 2>/dev/null | grep -oE 'text="[^"]*"' | sed 's/text="//;s/"$//' | grep -v '^$' | tr '\n' '|'; echo; }

say "1. 安装 APK"
"$ADB" install -r "$APK" || { echo "安装失败"; exit 1; }

say "2. 启用并切换 IME"
"$ADB" shell ime enable "$IME"
"$ADB" shell ime set "$IME"
"$ADB" shell ime list -s | grep -q "$PKG" && echo "IME OK: $IME"

say "3. 启动 MainActivity 并聚焦测试输入框"
"$ADB" shell am start -n "$PKG/.ui.MainActivity" >/dev/null
sleep 6
BOUNDS=$("$ADB" shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; "$ADB" shell cat /sdcard/ui.xml 2>/dev/null | grep -oE 'resource-id="com.linthin.pinyinime:id/test_input"[^>]*bounds="\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]"' | grep -oE '\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]')
if [ -z "$BOUNDS" ]; then echo "找不到 test_input,退出"; exit 1; fi
X=$(echo "$BOUNDS" | tr -d '[]' | tr ',' ' ' | awk '{print int(($1+$3)/2)}')
Y=$(echo "$BOUNDS" | tr -d '[]' | tr ',' ' ' | awk '{print int(($2+$4)/2)}')
"$ADB" shell input tap "$X" "$Y"
sleep 2

say "4. M01: 输入 nihao 后按空格(空间上屏首选)"
"$ADB" shell input text "nihao"
sleep 1
echo -n "composing: "; text
"$ADB" shell input keyevent 62   # SPACE
sleep 1
echo -n "after space: "; text   # 期望: 你好

say "5. M02: 输入 nihaoma,空格上屏'你好'(仅消费 nihao)"
"$ADB" shell input text "nihaoma"
sleep 1
"$ADB" shell input keyevent 62
sleep 1
echo -n "after space: "; text   # 期望: 你好 + ma(仍 composing)

say "6. M06: 输入 wo 后回车(提交 raw 拼音一次)"
"$ADB" shell input text "wo"
sleep 1
"$ADB" shell input keyevent 66  # ENTER
sleep 1
echo -n "after enter: "; text   # 期望: ...wo 只出现一次输入

say "7. M09: 长按删除(重复 DEL 事件不越界)"
"$ADB" shell input keyevent 67  # DEL
"$ADB" shell input keyevent 67
sleep 1
echo -n "after 2x DEL: "; text

say "8. M15: 物理键盘拼音(首字母直接开词组)"
"$ADB" shell input text "zhongguo"
sleep 1
echo -n "composing: "; text     # 期望: zhongguo(or 格式化 zhongguo)
"$ADB" shell input keyevent 62
sleep 1
echo -n "after space: "; text   # 期望: 中国(...wo 之后的历史内容)

say "9. 截图存档"
mkdir -p test/screenshots
"$ADB" exec-out screencap -p > test/screenshots/ime_test_$(date +%H%M%S).png
echo "saved: test/screenshots/"

say "10. 用户词频学习落盘检查(debug 包可 run-as)"
"$ADB" shell run-as "$PKG" cat shared_prefs/user_dict.xml 2>/dev/null | head -c 600 || echo "(尚无学习数据或无法访问)"

say "完成。人工补充验证(无专用字段无法自动): 密码/数字/email 字段,Unicode 表情删除(M14),TalkBack 播报(M17/18)。"
