# 林拼音输入法 (Linth Pinyin IME)

一款面向 Android 的离线拼音输入法，覆盖市面拼音输入法的**基础能力**。

## 功能一览

| 功能 | 说明 |
|------|------|
| 全拼输入 | 连续输入拼音，自动分词显示（如 `ni'hao`） |
| 候选词栏 | 横向候选 + 可展开宫格 |
| 空格上屏 | 中文模式下空格确认首选候选 |
| 回车上屏 | 无候选/未选时上屏原始拼音；否则触发编辑器动作 |
| 中/英切换 | 键盘上「中/英」一键切换 |
| 符号键盘 | `?123` 数字符号，`符` 更多中文符号 |
| Shift / 大写锁定 | 单击 Shift，长按 Caps |
| 退格 | 先删拼音缓冲，再删已上屏文字；长按连续删除 |
| 用户词频 | 点选候选后提高该词排序 |
| 模糊拼音 | 设置中可选（zh/z、ch/c、sh/s、an/ang 等） |
| 引导页 | 启用输入法、切换输入法、测试输入框 |
| 完全离线 | 内置词库，不需要网络 |

## 环境要求

- Android Studio Hedgehog (2023.1) 或更新版本
- JDK 17（Android Studio 自带即可）
- Android SDK 34
- 真机或模拟器 **API 24+**

> 本机若只有命令行且未安装 Android SDK，请直接用 Android Studio 打开本项目编译。

## 打开与运行

1. 用 **Android Studio** 打开目录 `linthIn`（即本仓库根目录）
2. 等待 Gradle 同步完成
3. 连接手机（开启 USB 调试）或启动模拟器
4. 点击 **Run** 安装 `林拼音输入法`
5. 打开应用，按提示：
   - **启用输入法** → 系统设置里勾选「林拼音输入法」
   - **选择为当前输入法**
   - 在测试框中输入 `nihao`、`zhongguo` 等验证

## 项目结构

```
app/src/main/
├── java/com/linthin/pinyinime/
│   ├── PinyinImeService.kt          # 输入法服务（核心）
│   ├── engine/
│   │   ├── PinyinEngine.kt          # 拼音解码 / 候选排序
│   │   ├── PinyinDictionary.kt      # 词库加载
│   │   ├── PinyinSyllables.kt       # 合法音节表
│   │   ├── FuzzyPinyin.kt           # 模糊音
│   │   └── UserDictionary.kt        # 用户词频
│   ├── keyboard/
│   │   ├── KeyboardView.kt          # 自绘键盘
│   │   ├── KeyDef.kt                # 键位布局
│   │   └── CandidateAdapter.kt      # 候选列表
│   ├── prefs/ImePrefs.kt
│   └── ui/                          # 引导页、设置页
├── assets/dict/pinyin_dict.txt      # 离线词库
└── res/                             # 布局与资源
```

## 词库格式

`assets/dict/pinyin_dict.txt`，每行：

```text
pinyin 词语 词频
nihao 你好 9000
```

- 以 `#` 或 `//` 开头的行为注释  
- 可自行追加词条后重新编译安装  

## 权限说明

仅使用输入法必需权限 `BIND_INPUT_METHOD`（系统绑定），**不申请**联网、读通讯录等敏感权限。

## 后续可扩展

- 更大词库 / 二元 co-occurrence 调序  
- 九键（T9）拼音  
- 滑行输入、双拼  
- 剪贴板候选、表情面板  
- 主题皮肤  

## License

学习与个人使用可自由修改。
