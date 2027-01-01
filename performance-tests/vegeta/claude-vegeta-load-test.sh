#!/usr/bin/env bash
# Load test: warm up once, run each rate several times, save the results.
# Needs: vegeta and jq installed on Ubuntu (sudo apt install jq).
# Written for vegeta 12.13.0.
#
# Examples:
#   bash performance-tests/vegeta/claude-vegeta-load-test.sh
#   RATES="5000 8000 12000" RUNS=4 DURATION=120s URL=http://localhost:1122/ticket/l2-cache/1/detail/1 bash performance-tests/vegeta/claude-vegeta-load-test.sh
#   URL=http://localhost:1122/ticket/l2-cache/1/detail/1 bash performance-tests/vegeta/claude-vegeta-load-test.sh

# Sample with GOMAXPROCS and workers
# VEGETA_CPUS=12 WORKERS=12 MAX_WORKERS=2000 MAX_CONNS=2000 \
# RATES="15000 20000 25000" RUNS=3 DURATION=120s \
# URL=http://localhost:1122/ticket/distributed-lock-l2-cache/1/detail/1 \
# bash performance-tests/vegeta/claude-vegeta-load-test.sh

# NOTE: LIVE=1 for RATES <= 8000, LIVE=0 for RATES >= 9000. If LIVE=1 for RATES >=9000,
#   Node Exporter: Sys Load, tasks running or waiting per core > 200%

# Step 1: Stop at the first error (-e), on unset variables (-u),
# and when any command in a pipe fails (pipefail).
set -euo pipefail

# Step 2: Settings. Each one can be overridden from the command line.
URL="${URL:-http://localhost:1122/ticket/no-cache/1/detail/1}"
RATES="${RATES:-500 1000 1500 2000}"    # requests per second to test
RUNS="${RUNS:-3}"                       # repeats of each rate
DURATION="${DURATION:-120s}"            # length of one measured run
WARMUP="${WARMUP:-60s}"                 # length of the warm-up
WARMUP_RATE="${WARMUP_RATE:-500}"       # warm-up requests per second
REST="${REST:-30}"                      # seconds to pause before each run
NOFILE="${NOFILE:-65535}"               # open file limit for this script
LIVE="${LIVE:-0}"                       # set LIVE=1 to draw real-time jplot charts in Kitty
VEGETA_CPUS="${VEGETA_CPUS:-12}"        # GOMAXPROCS: limits Vegeta Go runtime to N CPU cores (matches wrk -t12)
WORKERS="${WORKERS:-12}"                # Initial Vegeta worker goroutines
MAX_WORKERS="${MAX_WORKERS:-2000}"      # Upper cap on concurrent goroutines/requests (prevents socket explosion)
MAX_CONNS="${MAX_CONNS:-2000}"          # Max open idle TCP connections per target host (default 10000)

# Step 3: Raise the limit on open files for this script.
# Each network connection counts as one open file. When the server is slow,
# vegeta opens more connections to keep sending at the requested rate.
# Ubuntu's usual limit of 1024 can then give "too many open files".
#   ulimit -n 65535   allow up to 65535 open files
# It applies only to this script and the programs it starts (such as vegeta),
# needs no sudo up to the hard limit, and is gone when the script ends.
# It does NOT change the limit of your Spring Boot app or of MySQL.
# If 65535 is above this machine's hard limit (the maximum allowed without
# root), use the hard limit instead.
ulimit -n "$NOFILE" 2>/dev/null || ulimit -Sn "$(ulimit -Hn)"
echo "Open file limit: $(ulimit -n)"

# Step 4: Check the tools are installed, then create a new reports folder,
# named by date and time.
command -v vegeta >/dev/null || { echo "vegeta not found in PATH"; exit 1; }
command -v jq >/dev/null || { echo "Please install jq: sudo apt install jq"; exit 1; }

if [[ "$LIVE" == "1" ]]; then
  command -v jaggr >/dev/null || { echo "LIVE=1 requires jaggr in PATH"; exit 1; }
  command -v jplot >/dev/null || { echo "LIVE=1 requires jplot in PATH"; exit 1; }
fi

# Resolve the directory where this script lives so it works from any folder (even with spaces in path)
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
OUT="${SCRIPT_DIR}/reports/$(date +%Y%m%d-%H%M%S)"
mkdir -p "$OUT"

# Step 5: Warm up the JVM, connection pools (HikariCP pool) and caches. Not counted.
echo "Warm-up: ${WARMUP_RATE} RPS for ${WARMUP} (not counted)"
echo "GET $URL" | GOMAXPROCS="$VEGETA_CPUS" vegeta attack \
  -rate="$WARMUP_RATE" \
  -duration="$WARMUP" \
  -workers="$WORKERS" \
  -max-workers="$MAX_WORKERS" \
  -connections="$MAX_CONNS" | \
  vegeta report > "$OUT/warmup.txt"

# Step 6: Write the header line of the summary table (10 columns matching jq @csv output).
echo "url,rps,run,start,success_pct,throughput,p50_ms,p95_ms,p99_ms,max_ms" > "$OUT/summary.csv"

# Step 7: For every rate, repeat the measurement RUNS times.
for rate in $RATES; do
  for run in $(seq 1 "$RUNS"); do
    # 7a: Rest, so JVM GC, TCP sockets, and CPU cool down between runs.
    sleep "$REST"
    name="$OUT/rps${rate}-run${run}"
    start="$(date '+%F %T')"    # use this to match gc.log and Grafana
    echo "Running ${rate} RPS, run ${run} of ${RUNS}"

    # 7b: Send HTTP requests at a fixed rate and save raw binary results to $name.bin.
    # If LIVE=1, convert latency from nanoseconds to milliseconds and plot live in Kitty.
    # Use vegeta encode, vegeta dump was deprecated in Vegeta v12+
    # Note: Do NOT put '#' comments inside a multi-line '|' pipe in Bash.
    if [[ "$LIVE" == "1" ]]; then
      echo "GET $URL" | GOMAXPROCS="$VEGETA_CPUS" vegeta attack \
        -rate="$rate" \
        -duration="$DURATION" \
        -workers="$WORKERS" \
        -max-workers="$MAX_WORKERS" \
        -connections="$MAX_CONNS" | \
        tee "$name.bin" | \
        vegeta encode | \
        jq -c --unbuffered '.latency /= 1000000' | \
        jaggr @count=rps \
              hist\[100,200,300,400,500\]:code \
              p25,p50,p95:latency \
              sum:bytes_in \
              sum:bytes_out | \
        jplot rps+code.hist.100+code.hist.200+code.hist.300+code.hist.400+code.hist.500 \
              latency.p95+latency.p50+latency.p25 \
              bytes_in.sum+bytes_out.sum
    else
      echo "GET $URL" | GOMAXPROCS="$VEGETA_CPUS" vegeta attack \
        -rate="$rate" \
        -duration="$DURATION" \
        -workers="$WORKERS" \
        -max-workers="$MAX_WORKERS" \
        -connections="$MAX_CONNS" \
        > "$name.bin"
    fi

    # 7c: Make a readable report and a latency plot from the raw results.
    vegeta report < "$name.bin" > "$name.txt"
    vegeta plot -threshold=10000 < "$name.bin" > "$name.html"

    # 7d: Add one line to the summary. Vegeta reports latency in nanoseconds, so divide by 1,000,000 to get milliseconds.
    # How this jq pipeline works:
    #   - `vegeta report -type=json` outputs summary stats in JSON (latencies are in nanoseconds).
    #   - `jq -r` outputs raw text without extra outer quotes.
    #   - `--arg u "\$URL" --arg r "\$rate" --arg n "\$run" --arg s "\$start"` safely passes bash
    #     variables into jq as $u, $r, $n, and $s (preventing syntax errors if URL has special chars).
    #   - `.latencies."50th"/1e6` divides nanoseconds by 1,000,000 (1e6) to convert to milliseconds.
    #   - `| @csv` formats the 10-item array as a valid, properly quoted CSV row.
    vegeta report -type=json < "$name.bin" | \
      jq -r --arg u "$URL" --arg r "$rate" --arg n "$run" --arg s "$start" \
        '[$u, $r, $n, $s, .success*100, .throughput, .latencies."50th"/1e6, .latencies."95th"/1e6, .latencies."99th"/1e6, .latencies.max/1e6] | @csv' \
        >> "$OUT/summary.csv"
  done
done

# Step 8: Finished.
echo "Done. See $OUT/summary.csv"
