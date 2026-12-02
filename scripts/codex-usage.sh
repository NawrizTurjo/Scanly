#!/usr/bin/env bash
# Prints Codex 5h + weekly usage and how many Codex agents may be started now.
# Usage: bash codex-usage.sh          (human-readable + gate)
#        bash codex-usage.sh --raw    (full JSON)
#        bash codex-usage.sh --gate   (prints only the allowed agent count: 0, 1 or 2)
# Rules (5-hour window): >85% -> 0 agents (start nothing), >60% -> 1 agent, else max 2.
# Models: terra = lighter tasks, sol = independent validation.
# Exit code: 0 if at least one agent is allowed, 1 if none or usage could not be read.
out=$( (printf '%s\n' \
 '{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"clientInfo":{"name":"usage","version":"1"}}}' \
 '{"jsonrpc":"2.0","method":"initialized"}' \
 '{"jsonrpc":"2.0","id":2,"method":"account/rateLimits/read"}'; sleep 5) | timeout 12 codex app-server 2>/dev/null | grep '"id":2')
if [ "$1" = "--raw" ]; then echo "$out"; exit 0; fi
if [ -z "$out" ]; then echo "Could not read Codex usage; treat as 0 agents allowed." >&2; [ "$1" = "--gate" ] && echo 0; exit 1; fi
node -e '
const r=JSON.parse(process.argv[1]).result.rateLimits;
const p=r.primary.usedPercent;
const allowed = r.rateLimitReachedType ? 0 : p>85 ? 0 : p>60 ? 1 : 2;
if (process.argv[2]==="--gate") { console.log(allowed); process.exit(allowed>0?0:1); }
const f=(w,n)=>console.log(n+": "+w.usedPercent+"% used, resets "+new Date(w.resetsAt*1000).toLocaleString());
f(r.primary,"5-hour"); f(r.secondary,"weekly");
console.log("plan: "+r.planType+" | limit reached: "+(r.rateLimitReachedType||"no"));
console.log("agents allowed now: "+allowed+(allowed===0?" (do not start any Codex task)":"")+" | terra = light tasks, sol = independent validation");
process.exit(allowed>0?0:1);
' "$out" "$1"
