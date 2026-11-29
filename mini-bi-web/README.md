# mini-bi-web

基于 **Vue 3 + TypeScript + Vite + Arco Design Vue + ECharts 5** 的 Mini BI 前端工程，已配置好开发代理与单 JAR 构建输出路径。

## 启动与单 JAR 打包

需本机安装 Node 18+ / 20+：

```bash
cd /Users/a1/Documents/Gemini/bi/mini-bi-web
npm install

# 1. 开发模式（自动代理 /api 到 http://localhost:8080 的 mini-bi-server）
npm run dev

# 2. 生产构建（直接输出到 ../mini-bi-server/src/main/resources/static）
npm run build
```

执行 `npm run build` 后，在 `mini-bi-server` 中运行 `mvn package` 即可将新版 Arco Design Vue 前端与后端打包为一个可执行单 JAR。
