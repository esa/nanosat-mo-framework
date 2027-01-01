#!/bin/sh
# =============================================================================
# Denial-of-service driver (run as root inside the barebone container).
#
# Brings up the real barebone Supervisor under linux-userspace isolation with
# access control enforced, has it install and run the dos App with one load, and
# measures the Supervisor before the load, while it runs and after it. The
# measurements are printed as name=value lines between the ---MEASURE--- and
# ---END--- markers, for the test to check.
#
# Arguments:
#   $1  the load: refused-calls, directory-add, stdout-flood or endless-line
#   $2  how many times the App does it
#   $3  the maximum size of the log of an App in a day, in KB
#   $4  the maximum heap of the Supervisor, in MB
# =============================================================================
set -e
LOAD=$1
COUNT=$2
MAX_APP_LOG_KB=$3
MAX_HEAP_MB=$4
NMF=/nanosat-mo-framework
CLI="$NMF/security-tools/cli-tool.jar"
APP_NAME=dos
REPORT=/tmp/dos-load-report
# The supervisor secret that the filesystem was generated with: every CLI call
# below presents it, as an operator on ground would
CRED="--credential-file $NMF/bootloader/supervisor-secret.credential"

echo "=== load: $LOAD, count: $COUNT ==="

# java is not on a login shell's PATH nor in the environment the Supervisor
# gives a launched App, so expose it where the default PATH finds it.
JAVA_BIN=$(command -v java || echo /opt/java/openjdk/bin/java)
ln -sf "$JAVA_BIN" /usr/local/bin/java

# sudo is needed for the nmf-admin -> App user switch under linux-userspace.
command -v sudo >/dev/null 2>&1 || { apt-get update >/dev/null 2>&1; \
    apt-get install -y --no-install-recommends sudo >/dev/null 2>&1; }

cd "$NMF"
./setup_linux_userspace.sh > /tmp/setup.log 2>&1 || echo "setup exit=$?"
CONFIG="$NMF/bootloader/config.properties"
if grep -q "^access-control=" "$CONFIG"; then
    sed -i "s/^access-control=.*/access-control=enforce/" "$CONFIG"
else
    echo "access-control=enforce" >> "$CONFIG"
fi
# The last value of a property is the one that is used
printf '\nesa.mo.nmf.apps.maxLogSizePerDayKb=%s\n' "$MAX_APP_LOG_KB" >> "$NMF/etc/logging.properties"

echo "=== start the Supervisor as nmf-admin ==="
su - nmf-admin -c "cd $NMF && JDK_JAVA_OPTIONS=-Xmx${MAX_HEAP_MB}m ./start_supervisor.sh" > /tmp/boot.log 2>&1 &
i=0
while [ $i -lt 90 ]; do [ -f "$NMF/bootloader/boot-confirmed" ] && break; i=$((i+1)); sleep 1; done
SUPLOG=$(ls -t "$NMF"/logs/supervisor/*.log 2>/dev/null | head -1)
URI=$(grep -o 'maltcp://[^ ]*-Directory' "$SUPLOG" 2>/dev/null | head -1)
echo "Directory URI = $URI"
[ -z "$URI" ] && { echo "NO URI - boot log tail:"; tail -30 /tmp/boot.log; exit 2; }

# The Supervisor runs as nmf-admin, and its JVM is the one java process of that user
SUP_PID=$(pgrep -u nmf-admin java | head -1)

# $1 is the prefix of the names: before, during or after.
# The time of a call from ground, which lists the packages as an operator would.
# Most of it is the start of the CLI. It must be answered within 20 seconds.
ground() {
    _start=$(date +%s%N)
    _out=$(timeout 20 java -jar "$CLI" software-management findPackage "*" $CRED -p nanosat-mo-supervisor -r "$URI" 2>&1 || true)
    _end=$(date +%s%N)
    if echo "$_out" | grep -q "Package name: "; then
        echo "$1.ground_ms=$(( (_end - _start) / 1000000 ))"
    else
        echo "$1.ground_ms=ERROR after $(( (_end - _start) / 1000000 )) ms: $(echo "$_out" | grep -i "error\|exception" | head -1)"
    fi
}

bytes_of() { cat "$@" 2>/dev/null | wc -c; }

# Waits until the Supervisor has written all that is waiting for its database: as
# long as it writes, the file is locked and the CLI cannot read it. SQLite keeps
# a journal next to the file during each transaction.
wait_for_database() {
    _start=$(date +%s%N)
    _last=$(( $(date +%s) + 120 ))
    _quiet=0
    while [ $_quiet -lt 10 ] && [ "$(date +%s)" -lt $_last ]; do
        if [ -f "$1-journal" ]; then _quiet=0; else _quiet=$((_quiet+1)); fi
        sleep 0.1
    done
    _busy_ms=$(( ($(date +%s%N) - _start) / 1000000 ))
}

# What the Supervisor uses, and what is on the storage
resources() {
    echo "$1.supervisor_memory_kb=$(awk '/VmRSS/{print $2}' "/proc/$SUP_PID/status")"
    echo "$1.supervisor_threads=$(awk '/Threads/{print $2}' "/proc/$SUP_PID/status")"
    echo "$1.supervisor_log_bytes=$(bytes_of "$NMF"/logs/supervisor/*.log)"
    echo "$1.app_log_bytes=$(bytes_of "$NMF"/logs/app_$APP_NAME/*.log)"
    echo "$1.out_of_memory_errors=$(cat "$NMF"/logs/supervisor/*.log | grep -c OutOfMemoryError)"
    # The Supervisor's Archive is read from its database file, so that no MO call is needed
    _db=$(find /home -path "*nanosat-mo-supervisor*" -name "comArchive*.db" 2>/dev/null | head -1)
    wait_for_database "$_db"
    echo "$1.database_busy_ms=$_busy_ms"
    rm -f /tmp/archive.json
    java -jar "$CLI" archive dump /tmp/archive.json -l "$_db" > /tmp/dump.log 2>&1 || true
    # The Supervisor stores objects when it starts, so without any object the dump has failed
    _objects=$(grep -c '"instanceId"' /tmp/archive.json 2>/dev/null || true)
    _refused=$(grep -c "org.ccsds.moims.mo.sm.structures.UnauthorisedCall" /tmp/archive.json 2>/dev/null || true)
    if [ "${_objects:-0}" -eq 0 ] || grep -q SQLITE_BUSY /tmp/dump.log; then
        _objects="UNKNOWN: $(grep -m 1 "SQLITE\|Exception" /tmp/dump.log || true)"
        _refused=$_objects
    fi
    echo "$1.archive_objects=$_objects"
    echo "$1.refused_calls_in_the_archive=$_refused"
}

# The Supervisor requires the checksum approved on ground, as in flight
PKG=$(basename "$(ls "$NMF"/packages/$APP_NAME-*.nmfpack | head -1)")
SHA256=$(sha256sum "$NMF/packages/$PKG" | cut -d" " -f1)
echo "=== install $PKG ==="
java -jar "$CLI" software-management install "$PKG" --sha256 "$SHA256" $CRED -r "$URI" 2>&1 \
    | grep -i "installed\|error\|severe\|refused" | head -5 || true
[ -f "$NMF/apps/$APP_NAME/start_app.sh" ] || { echo "install failed"; tail -20 /tmp/boot.log; exit 3; }

# Tell the App which load to run, in its working directory
printf 'LOAD=%s\nCOUNT=%s\n' "$LOAD" "$COUNT" > "$NMF/apps/$APP_NAME/dos-load"
chmod 644 "$NMF/apps/$APP_NAME/dos-load"

echo "---MEASURE---"
ground before
# How much one call from ground adds to the log of the Supervisor: the calls
# during the load are made by this script, so the test leaves them out
LOG_BYTES=$(bytes_of "$NMF"/logs/supervisor/*.log)
ground before
sleep 1
echo "before.log_bytes_per_ground_call=$(( $(bytes_of "$NMF"/logs/supervisor/*.log) - LOG_BYTES ))"
resources before
java -jar "$CLI" apps-launcher run "$APP_NAME" $CRED -r "$URI" 2>&1 | grep -i "error\|severe" | head -5 || true
LAST=$(( $(date +%s) + 60 ))
while [ "$(date +%s)" -lt "$LAST" ] && [ ! -f "$REPORT" ]; do ground during; done
ground after
resources after
sed 's/^/app./' "$REPORT" 2>/dev/null || echo "app.NO_REPORT=yes"
echo "---END---"

echo "---APP-LOG---"
tail -c 1000 "$NMF"/logs/app_$APP_NAME/*.log 2>/dev/null || true
echo "---END---"
