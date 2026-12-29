#!/usr/bin/env bash
set -u
cd /home/ubuntu/engplayer
start=$(date +%s)
for wait_seconds in 90 120 180 210; do
  elapsed=$(( $(date +%s) - start ))
  sleep_seconds=$wait_seconds
  echo "Asset retry in ${sleep_seconds}s (elapsed ${elapsed}s)" | tee -a assets/download.log
  sleep "$sleep_seconds"
  got_launcher=0
  got_logo=0
  for pair in 'launcher-source image-2' 'logo-source image-1'; do
    name=${pair%% *}
    suffix=${pair##* }
    code=$(curl -L --max-time 35 -sS -o "assets/$name.webp" -w '%{http_code}' "https://mydreatv-f3meq2rj.manus.space/manus-storage/public/async-images/r5TcD2ZKb7arNy0HcRNxX9/$suffix.webp" || true)
    if [ "$code" = 200 ] && python3 -c "from PIL import Image; p='assets/$name.webp'; im=Image.open(p); im.verify()" 2>/dev/null; then
      cp "assets/$name.webp" "assets/$name.valid.webp"
      echo "Asset $name valid: HTTP 200" | tee -a assets/download.log
      if [ "$name" = launcher-source ]; then got_launcher=1; else got_logo=1; fi
    else
      echo "Asset $name unavailable: HTTP $code / invalid image" | tee -a assets/download.log
    fi
  done
  if [ "$got_launcher" = 1 ] && [ "$got_logo" = 1 ]; then
    echo 'Both supplied assets valid; no fallback needed.' | tee -a assets/download.log
    touch assets/assets-ready
    exit 0
  fi
done
echo 'Ten-minute asset window exhausted; fallback generation authorized.' | tee -a assets/download.log
touch assets/fallback-authorized
