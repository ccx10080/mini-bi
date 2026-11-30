#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "$0")" && pwd)"
SERVER_DIR="$ROOT_DIR/mini-bi-server"
JAR_NAME="mini-bi-server-1.0.0-SNAPSHOT.jar"
JAR_PATH="$SERVER_DIR/target/$JAR_NAME"
LOG_FILE="$SERVER_DIR/mini-bi.log"
PID_FILE="$SERVER_DIR/mini-bi.pid"
PORT="${MINI_BI_PORT:-8080}"

# 自动探测 JDK 21（兼容 Apple Silicon Homebrew 与系统默认 java）
if [[ -z "${JAVA_HOME:-}" && -d "/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home" ]]; then
  export JAVA_HOME="/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home"
elif [[ -z "${JAVA_HOME:-}" && -d "/opt/homebrew/Cellar/openjdk@21" ]]; then
  JDK_DIR="$(find /opt/homebrew/Cellar/openjdk@21 -maxdepth 4 -type d -name Home 2>/dev/null | head -n 1 || true)"
  [[ -n "$JDK_DIR" ]] && export JAVA_HOME="$JDK_DIR"
fi
export PATH="${JAVA_HOME:+$JAVA_HOME/bin:}/opt/homebrew/bin:/usr/local/bin:$PATH"

find_pids() {
  pgrep -f "$JAR_NAME" 2>/dev/null || true
}

cmd_stop() {
  local pids
  pids="$(find_pids)"
  if [[ -z "$pids" ]]; then
    rm -f "$PID_FILE"
    echo "[mini-bi] 当前没有运行中的服务进程。"
    return 0
  fi
  echo "[mini-bi] 正在停止进程: $pids"
  kill $pids 2>/dev/null || true
  for _ in {1..15}; do
    if [[ -z "$(find_pids)" ]]; then
      rm -f "$PID_FILE"
      echo "[mini-bi] 服务已停止。"
      return 0
    fi
    sleep 0.4
  done
  echo "[mini-bi] 进程未及时退出，执行强制停止..."
  kill -9 $(find_pids) 2>/dev/null || true
  rm -f "$PID_FILE"
  echo "[mini-bi] 服务已强制停止。"
}

cmd_start() {
  if [[ ! -f "$JAR_PATH" ]]; then
    echo "[mini-bi] 未找到 $JAR_PATH，请先执行: ./mini-bi.sh build"
    exit 1
  fi
  if [[ -n "$(find_pids)" ]]; then
    echo "[mini-bi] 服务已在运行中 (PID: $(find_pids))。如需重启请运行: ./mini-bi.sh restart"
    return 0
  fi
  echo "[mini-bi] 正在后台启动 Mini BI (端口 $PORT)..."
  cd "$SERVER_DIR"
  nohup java -Xms512m -Xmx2g -Dserver.port="$PORT" -jar "$JAR_PATH" > "$LOG_FILE" 2>&1 &
  local pid=$!
  echo "$pid" > "$PID_FILE"

  for _ in {1..30}; do
    if ! kill -0 "$pid" 2>/dev/null; then
      echo "[mini-bi] 启动失败，最近日志如下："
      tail -n 30 "$LOG_FILE"
      exit 1
    fi
    if grep -q "Started MiniBiApplication" "$LOG_FILE" 2>/dev/null; then
      echo "[mini-bi] 启动成功 (PID: $pid)"
      echo "  - 访问地址: http://localhost:$PORT"
      echo "  - 数据看板: http://localhost:$PORT/#/dashboard"
      echo "  - 多维探索: http://localhost:$PORT/#/explore"
      echo "  - 日志文件: $LOG_FILE"
      return 0
    fi
    sleep 0.5
  done
  echo "[mini-bi] 服务仍在初始化中 (PID: $pid)，可执行 ./mini-bi.sh logs 查看启动日志。"
}

cmd_restart() {
  cmd_stop
  cmd_start
}

cmd_status() {
  local pids
  pids="$(find_pids)"
  if [[ -n "$pids" ]]; then
    echo "[mini-bi] 运行中 (PID: $pids, 端口: $PORT) -> http://localhost:$PORT"
  else
    echo "[mini-bi] 未运行"
  fi
}

cmd_logs() {
  if [[ ! -f "$LOG_FILE" ]]; then
    echo "[mini-bi] 暂无日志文件: $LOG_FILE"
    exit 0
  fi
  tail -n 80 -f "$LOG_FILE"
}

cmd_build() {
  echo "[mini-bi] 1/3 安装 mini-olap-engine..."
  (cd "$ROOT_DIR/mini-olap-engine" && mvn -o install -DskipTests)
  echo "[mini-bi] 2/3 构建前端 mini-bi-web..."
  (cd "$ROOT_DIR/mini-bi-web" && npm run build)
  echo "[mini-bi] 3/3 打包单 JAR mini-bi-server..."
  (cd "$SERVER_DIR" && mvn -o package -DskipTests)
  echo "[mini-bi] 构建完成: $JAR_PATH"
}

cmd_push() {
  cd "$ROOT_DIR"
  local ahead
  ahead="$(git log --oneline @{u}..HEAD 2>/dev/null || true)"
  if [[ -z "$ahead" ]]; then
    echo "[mini-bi] 本地分支与远程已同步，无需推送。"
    return 0
  fi
  echo "[mini-bi] 即将推送以下提交到远程 GitHub："
  echo "$ahead"
  git push
  echo "[mini-bi] Git 推送完成。"
}

cmd_up() {
  cmd_restart
  cmd_push
}

usage() {
  cat <<EOF
Mini BI 终端管理脚本

用法: ./mini-bi.sh <命令>

命令:
  start     后台启动单 JAR 服务（默认端口 8080）
  stop      停止运行中的服务
  restart   重启服务（停止旧进程并拉起最新 JAR）
  status    查看运行状态
  logs      实时查看服务日志
  build     全量离线编译打包（内核 + 前端 + 单 JAR）
  push      推送本地未同步的 Git 提交到 GitHub
  up        一键重启最新服务并推送 Git 提交
EOF
}

case "${1:-up}" in
  start)   cmd_start ;;
  stop)    cmd_stop ;;
  restart) cmd_restart ;;
  status)  cmd_status ;;
  logs)    cmd_logs ;;
  build)   cmd_build ;;
  push)    cmd_push ;;
  up)      cmd_up ;;
  -h|--help|help) usage ;;
  *)
    echo "[mini-bi] 未知命令: $1"
    usage
    exit 1
    ;;
esac
