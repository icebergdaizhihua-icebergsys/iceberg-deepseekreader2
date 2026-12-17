# DeepSeek Archive Android 3.0

原生 Kotlin + Jetpack Compose 的离线 DeepSeek 聊天归档阅读器。  
支持 2026 新版 `chat_sessions` 分文件导出、Markdown 排版、离线 KaTeX 公式、
图片预览与附件查看。

> 注释及开发者：**Iceberg Archaeology Project · icebergdaizhihua**  
> 软件著作权：**© 2026 Iceberg Archaeology Project · icebergdaizhihua · @Xu QunYi**

## 3.0 特性

- minSdk 26，targetSdk 36，只打包 `arm64-v8a`
- 默认白底黑字，可切换纯黑底白字
- 手机侧滑侧边栏 / 宽屏常驻侧边栏
- 支持 2026 新版导出：
  ```text
  deepseek_data-日期/
  ├─ user.json
  ├─ chat_session_index.json
  └─ chat_sessions/
     ├─ <uuid>.json
     └─ <uuid>_files/
  ```
- 同时兼容旧版 `conversations.json`
- 流式读取，一次只保留一个会话对象；全部处理在本机完成
- 随 APK 打包 SQLite 3.49 + FTS5，不依赖系统 SQLite
- 中文单字、双字、长词、英文数字词元、AND、OR、精确短语搜索
- 5GB 应用私有数据硬上限；附件本体直接从 SAF 原目录读取，不复制进数据库
- 不声明 `INTERNET` 权限，不依赖 Google Play 服务

## Markdown 与公式

- 普通 Markdown 使用 Markwon/CommonMark 渲染：标题、粗体、斜体、列表、引用、代码、表格
- 不再把 `#`、`**`、`*` 等 Markdown 排版标记直接显示在正文里
- 普通文本中的 `C#`、`2 * 3`、数组、代码围栏、转义 `\*` 与 `\#` 不会被误删
- 含公式的消息使用本地打包的 **marked + KaTeX** 离线渲染
- 支持 `\( ... \)`、`\[ ... \]`、`$...$`、`$$...$$`
- WebView 禁用网络加载；Markdown HTML 会先移除脚本、事件属性和 `javascript:` URL

## 图片与文件

- 解析新版 `FILE / THINK / TOOL_SEARCH / TOOL_OPEN / TOOL_IMAGE_SEARCH / READ_LINK / TEMPLATE_RESPONSE`
- `_files` 中的图片在消息内显示缩略图，点击全屏查看
- 文本附件可在 APP 内预览，其他文件可调用系统应用打开
- `export_path: null` 表示 DeepSeek 导出时没有包含文件本体，此时只显示名称与元数据

## 构建

要求：

- JDK 17
- Android SDK Platform 36.1
- Android SDK Build-Tools 36.1.0
- 设置 `JAVA_HOME` 与 `ANDROID_HOME`

Linux/macOS：

```bash
chmod +x gradlew
./gradlew --no-daemon testDebugUnitTest lintDebug assembleDebug assembleRelease
```

Windows：

```powershell
.\gradlew.bat --no-daemon testDebugUnitTest lintDebug assembleDebug assembleRelease
```

Release 未签名 APK：

```text
app/build/outputs/apk/release/app-release-unsigned.apk
```

正式发布必须使用自己的发布密钥签名，密钥绝不提交到仓库。

## 隐私

- 不登录、不抓取、不修改 DeepSeek 账号
- 不把聊天内容发送到网络
- 不包含真实导出样本、数据库、诊断报告或签名密钥
- Android 私有数据可在侧边栏“清空资料库”中删除

详见 [PRIVACY.md](PRIVACY.md)、[SECURITY.md](SECURITY.md) 和 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。

## 许可

本项目源码采用“源码可见、保留所有权利”的专有许可，详见 [LICENSE](LICENSE)。

