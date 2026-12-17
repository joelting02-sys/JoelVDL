# JoelVDL (`joel-video-dl`) 项目工作规则

- **应用名 / 包名**：用户可见品牌为 **`JoelVDL`**，Android 包名固定为 `com.joel.videodl`（禁止随意修改，以免手机端覆盖安装产生双图标或丢失 Cookie/设置）。
- **GitHub 仓库**：`https://github.com/joelting02-sys/JoelVDL`（公开仓库，供手机端免令牌直连 GitHub Releases 一键更新）。
- **每次发版必须推送 GitHub（强制规则）**：
  1. 每次修改代码并提升 `app/build.gradle.kts` 中的 `versionCode` / `versionName` 后，须通过 `%TEMP%` `--init-script` 编译并通过 `testDebugUnitTest assembleRelease` 与 `apksigner` 验签（签名密钥路径读自未入库的 `local.properties` `debug.keystore`）。
  2. 将正式 APK 保存至 `apk/JoelVDL-v<version>.apk` 并生成 `apk/JoelVDL-v<version>.apk.sha256`（旧版 APK 送 Windows 回收站）。
  3. **必须**运行 `scripts/publish-github-release.ps1 -Version "<version>" -Notes "<更新说明>"`（或等价 `git push origin main` + `gh release create v<version> apk/JoelVDL-v<version>.apk apk/JoelVDL-v<version>.apk.sha256`），确保源码提交与 Release APK 同步上线，方便 Joel 直接在手机端「设置 → 应用更新」一键点击覆盖更新。
- **隐私与脱敏底线**：`local.properties`、`apk/`、`.gradle/`、`.kotlin/`、`build*/`、`*.keystore` 严禁入库；提交前须核查 `git status` 与 diff 不含本机个人绝对路径或任何密钥/令牌。
