#!/usr/bin/env bash
# 上游更新脚本：把两个上游的新版本源码替换进 vendor/，并重放构建适配 patch。
#
# 用法：
#   scripts/update-upstream.sh openhc <版本或 main>   # 例：scripts/update-upstream.sh openhc v0.3.1
#   scripts/update-upstream.sh diplay v0.2.23
#   scripts/update-upstream.sh all                    # 两个上游都拉最新 main/release
#
# 原理（《合并方案》§5.2）：vendor/ 内是上游原始源码，本仓库所有手写代码都在
# bridge/、duo/、scripts/、patches/、ci/，因此替换 vendor 是纯文件替换。
# 构建适配通过 patches/vendor-toolchain-agp9-sdk36.patch 重放；
# 上游若改动了 patch 触及的行，git apply 会失败并明确报出，人工介入即可。
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

UPSTREAM_REPO_openhc="https://github.com/GGBondLab/OpenHC"
UPSTREAM_REPO_diplay="https://github.com/shihabal3amri/DiPlay"

fetch_tarball() { # $1=repo url  $2=ref  $3=输出文件
    local url="$1" ref="$2" out="$3"
    # github.com 主站直连不稳时，自动走镜像前缀。
    if [ -n "${GH_MIRROR:-}" ]; then url="${GH_MIRROR}${url}"; fi
    local ref_path="$ref"
    [ "$ref" = "main" ] && ref_path="refs/heads/main" || ref_path="refs/tags/$ref"
    echo ">> 下载 $url/archive/$ref_path"
    curl -fL --retry 3 -o "$out" "$url/archive/$ref_path.tar.gz"
}

replace_vendor() { # $1=名称  $2=上游repo  $3=ref
    local name="$1" repo="$2" ref="$3"
    local tmp="/tmp/${name}-update.tar.gz"
    fetch_tarball "$repo" "$ref" "$tmp"

    local stage="/tmp/${name}-stage"
    rm -rf "$stage" && mkdir -p "$stage"
    tar -xzf "$tmp" -C "$stage" --strip-components=1

    # 排除上游的站点/截图等非编译资产，保持 vendor 轻量。
    rm -rf "$stage/site" "$stage/docs/screenshots" 2>/dev/null || true

    echo ">> 替换 vendor/$name"
    rm -rf "vendor/$name"
    mkdir -p "vendor/$name"
    cp -a "$stage/." "vendor/$name/"

    echo ">> 重放构建适配 patch"
    for p in patches/vendor-*.patch; do
        [ -e "$p" ] || continue
        if git apply --check "$p" 2>/dev/null; then
            git apply "$p"
            echo "   应用 $p"
        else
            echo "!! patch 不再适用于新版上游：$p" >&2
            echo "   请人工比对 vendor/$name 的构建脚本后更新 patch。" >&2
            exit 1
        fi
    done

    git add "vendor/$name"
    git commit -m "vendor($name): 更新到 $ref" || echo "（无变化）"
    echo "✅ vendor/$name 已更新到 $ref"
}

latest_tag() { # $1=repo → 输出最新正式 release tag（走 GitHub API，限流时可传 GITHUB_TOKEN）
    local repo="$1"
    local auth=()
    [ -n "${GITHUB_TOKEN:-}" ] && auth=(-H "Authorization: Bearer $GITHUB_TOKEN")
    curl -sfL "${auth[@]}" -H "User-Agent: openhcdiplay-ci" \
        "https://api.github.com/repos/$repo/releases/latest" | grep -o '"tag_name": *"[^"]*"' | head -1 | cut -d'"' -f4
}

case "${1:-}" in
    openhc)
        replace_vendor openhc "$UPSTREAM_REPO_openhc" "${2:?用法: update-upstream.sh openhc <tag|main>}"
        ;;
    diplay)
        replace_vendor diplay "$UPSTREAM_REPO_diplay" "${2:?用法: update-upstream.sh diplay <tag|main>}"
        ;;
    all)
        replace_vendor openhc "$UPSTREAM_REPO_openhc" "${OPENHC_REF:-$(latest_tag GGBondLab/OpenHC)}"
        replace_vendor diplay "$UPSTREAM_REPO_diplay" "${DIPLAY_REF:-$(latest_tag shihabal3amri/DiPlay)}"
        ;;
    *)
        echo "用法: $0 {openhc <tag|main> | diplay <tag|main> | all}" >&2
        exit 1
        ;;
esac

echo ""
echo "下一步：跑一次构建验证 —— ./gradlew :duo:assembleDebug"
