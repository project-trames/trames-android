set -eu
test "$(cat /proc/1/comm)" = systemd
systemctl is-active basic.target > /work/systemd.log
cleanup() {
 systemctl stop trames-android-oneshot.service trames-android-notify.service >> /work/systemd.log 2>&1 || :
 rm -f /run/systemd/system/trames-android-oneshot.service /run/systemd/system/trames-android-notify.service
 systemctl daemon-reload >> /work/systemd.log 2>&1 || :
}
trap cleanup EXIT
cat > /run/systemd/system/trames-android-oneshot.service <<'UNIT'
[Service]
Type=oneshot
ExecStart=/acceptance/systemd-boot --oneshot
RemainAfterExit=yes
StandardOutput=journal
UNIT
cat > /run/systemd/system/trames-android-notify.service <<'UNIT'
[Service]
Type=notify
ExecStart=/acceptance/systemd-boot --notify
StandardOutput=journal
TimeoutStopSec=2s
UNIT
systemctl daemon-reload
systemctl start trames-android-oneshot.service trames-android-notify.service
systemctl is-active trames-android-oneshot.service trames-android-notify.service >> /work/systemd.log
journalctl --no-pager -u trames-android-oneshot.service -o cat -n 20 > /work/journal.log
grep -q TRAMES_SYSTEMD_SERVICE_OK /work/journal.log
systemctl restart trames-android-notify.service
systemctl is-active trames-android-notify.service >> /work/systemd.log
systemctl stop trames-android-notify.service
test "$(systemctl is-active trames-android-notify.service || :)" = inactive
systemctl --no-legend --plain --state=failed list-units > /work/failed-units.log
test ! -s /work/failed-units.log
printf 'systemd: ok\n' > /work/systemd.result
