#!/system/bin/sh
# Charger Boot — only this app's own init configuration is managed.
# All operations run as root in PID 1's mount namespace.
ACTION="${1:-diagnose}"
DIR=/system/etc/init
TARGET="$DIR/zz_migue_charger_boot.rc"
MOUNTINFO=/proc/self/mountinfo
BOOTID=/proc/sys/kernel/random/boot_id
PAYLOAD='# Charger Boot by Migue / v1
on charger
    setprop sys.boot_from_charger_mode 1'
TMP=''
REMOUNTED=0
LOCK=''
MNT=''
MODE=''
CREATED=0
COMPLETE=0

say() { printf '%s\n' "$*"; }
fail() { say "ERROR=$*"; exit 1; }
prop() { getprop "$1" 2>/dev/null; }
owned() {
    [ -f "$TARGET" ] && [ ! -L "$TARGET" ] &&
    printf '%s\n' "$PAYLOAD" | cmp -s - "$TARGET"
}
mount_record() {
    awk -v p="$DIR" '
        ($5=="/" || p==$5 || index(p,$5 "/")==1) {
            if(length($5)>=n) {
                for(i=7;i<=NF;i++) if($i=="-") {
                    n=length($5); s=$5 "|" $6 "|" $(i+1) "|" $(i+2) "|" $3 "|" $4
                    break
                }
            }
        } END{print s}' "$MOUNTINFO"
}
mount_parse() {
    record="$(mount_record)"
    oldIFS="$IFS"; IFS='|'; set -- $record; IFS="$oldIFS"
    MNT="${1:-}"; MODE="${2:-}"; FS="${3:-}"; SOURCE="${4:-}"; MAJMIN="${5:-}"; SUBROOT="${6:-}"
}
restore_mount() {
    if [ "$REMOUNTED" = 1 ]; then
        sync
        if mount -o remount,ro "$MNT"; then
            mount_parse
            case ",$MODE," in *,ro,*) REMOUNTED=0; return 0;; esac
        fi
        say "WARNING=No se pudo confirmar el retorno de la partición a solo lectura."
        return 1
    fi
    return 0
}
finish() {
    result=$?
    trap - EXIT HUP INT TERM
    if [ "$CREATED" = 1 ] && [ "$COMPLETE" != 1 ] && owned; then
        rm -f "$TARGET" || say "WARNING=No se pudo retirar la regla tras el error."
    fi
    [ -z "$TMP" ] || rm -f "$TMP"
    restore_mount || result=1
    [ -z "$LOCK" ] || rmdir "$LOCK" 2>/dev/null
    exit "$result"
}
check_init() {
    CHARGER=0; TRANSITION=0
    for f in /init.rc /init.*.rc /system/etc/init/hw/*.rc /system/etc/init/*.rc /vendor/etc/init/hw/*.rc /vendor/etc/init/*.rc /odm/etc/init/*.rc; do
        [ -f "$f" ] || continue
        [ "$f" = "$TARGET" ] && continue
        if grep -Eq '^[[:space:]]*on[[:space:]]+charger([[:space:]]|$)' "$f"; then
            CHARGER=1; say "CHARGER_RC=$f"
        fi
        if awk '
            /^[[:space:]]*(on|service|import)[[:space:]]/ {
                active=($0 ~ /^[[:space:]]*on[[:space:]]+property:sys\.boot_from_charger_mode=1[[:space:]]*$/)
            }
            active && /^[[:space:]]*trigger[[:space:]]+late-init([[:space:]]|$)/ { found=1 }
            END {exit !found}
        ' "$f"; then
            TRANSITION=1; say "TRANSITION_RC=$f"
        fi
        grep -En '^[[:space:]]*service[[:space:]]+[^[:space:]]+[[:space:]]+[^[:space:]]*(/lpm|/playlpm)([[:space:]]|$)' "$f" 2>/dev/null | while IFS= read -r line; do
            say "LPM_SERVICE=$f:$line"
        done
    done
}
deny() { say "BLOCK=$*"; READY=0; }
preflight() {
    READY=1; REMOVE_READY=1
    model="$(prop ro.product.model)"
    manufacturer="$(prop ro.product.manufacturer | tr '[:upper:]' '[:lower:]')"
    sdk="$(prop ro.build.version.sdk)"
    verified="$(prop ro.boot.verifiedbootstate)"
    verity="$(prop ro.boot.veritymode)"
    unlocked="$(prop ro.boot.vbmeta.device_state)"
    locked="$(prop ro.boot.flash.locked)"
    enabled="$(prop ro.enable_boot_charger_mode)"
    say "MODEL=$model"
    say "MANUFACTURER=$manufacturer"
    say "SDK=$sdk"
    say "BUILD=$(prop ro.build.display.id)"
    say "HARDWARE=$(prop ro.hardware)"
    say "BOOT_MODE=$(prop ro.bootmode)"
    say "BOOT_REASON=$(prop ro.boot.bootreason)"
    say "BOOT_ID=$(cat "$BOOTID" 2>/dev/null)"
    say "NATIVE_CHARGER_CONTINUE=${enabled:-no declarada}"
    say "VERIFIED_BOOT=${verified:-no declarado}"
    say "VERITY_MODE=${verity:-no declarado}"
    say "VBMETA_DEVICE_STATE=${unlocked:-no declarado}"
    say "FLASH_LOCKED=${locked:-no declarado}"
    say "SELINUX=$(getenforce 2>/dev/null)"
    say "MAGISK=$(magisk -v 2>/dev/null)"
    say "BATTERY=$(cat /sys/class/power_supply/battery/capacity 2>/dev/null)"
    for f in /system/bin/lpm /system/bin/playlpm /vendor/bin/lpm /vendor/bin/playlpm; do
        [ -e "$f" ] && say "LPM=$(ls -lZ "$f" 2>/dev/null)"
    done
    selfns="$(readlink /proc/self/ns/mnt 2>/dev/null)"
    initns="$(readlink /proc/1/ns/mnt 2>/dev/null)"
    if [ -z "$initns" ] || [ "$selfns" != "$initns" ]; then
        say 'GLOBAL_NS=0'
        deny 'Root fuera del espacio de montaje de init. Habilitá espacio global en Magisk.'
        REMOVE_READY=0
    else
        say 'GLOBAL_NS=1'
    fi
    case "$model" in SM-A105*) :;; *) deny 'Modelo distinto de Galaxy A10 SM-A105.';; esac
    [ "$manufacturer" = samsung ] || deny 'Fabricante diferente de Samsung.'
    [ "$sdk" = 30 ] || deny 'Esta versión solo aplica cambios en Android 11 (API 30).'
    if [ "$verified" != orange ] && [ "$unlocked" != unlocked ] && [ "$locked" != 0 ]; then
        deny 'No se confirmó bootloader desbloqueado.'
        REMOVE_READY=0
    fi
    case "$verity" in enforcing|restart|eio|panic) deny 'Verificación activa: no se modificará la partición.'; REMOVE_READY=0;; esac
    mount_parse
    say "MOUNT=$MNT"
    say "MOUNT_OPTIONS=$MODE"
    say "FS=$FS"
    say "BLOCK_SOURCE=$SOURCE"
    say "MOUNT_SUBROOT=$SUBROOT"
    devpath="$(readlink -f "/sys/dev/block/$MAJMIN" 2>/dev/null)"
    say "DEVICE_PATH=$devpath"
    # A physical ext4 mount, not an overlay, bind mount or dm device.
    case "$MNT" in /|/system) :;; *) deny 'Montaje de /system/etc/init no reconocido.'; REMOVE_READY=0;; esac
    [ "$FS" = ext4 ] || { deny 'Sistema no ext4; no se realizará remount ni modificación.'; REMOVE_READY=0; }
    [ "$SUBROOT" = / ] || { deny 'Montaje parcial/bind no admitido.'; REMOVE_READY=0; }
    case "$SOURCE" in
        /dev/block/*) :;;
        /dev/root)
            # Samsung A10 uses this kernel root alias. mountinfo major:minor and
            # the sysfs physical block-device check below are authoritative.
            if [ "$MNT" = / ]; then say 'ROOT_ALIAS=verified_by_major_minor'
            else deny 'Alias /dev/root fuera del montaje raíz.'; REMOVE_READY=0; fi;;
        *) deny 'Origen de bloques no identificado.'; REMOVE_READY=0;;
    esac
    case "$devpath" in /sys/devices/*/block/*)
        case "$devpath" in */virtual/*|*/dm-*|*/loop*) deny 'Dispositivo virtual o verificado no admitido.'; REMOVE_READY=0;; esac;;
        *) deny 'No se pudo confirmar una partición física.'; REMOVE_READY=0;;
    esac
    [ -d "$DIR" ] && [ ! -L "$DIR" ] || { deny 'Directorio init ausente o no válido.'; REMOVE_READY=0; }
    if [ -e "$TARGET" ] || [ -L "$TARGET" ]; then
        if owned; then say 'INSTALLED=1'; else
            say 'INSTALLED=conflict'
            deny 'Ya existe un archivo distinto con el nombre reservado.'
            REMOVE_READY=0
        fi
    else say 'INSTALLED=0'; fi
    check_init
    [ "$CHARGER" = 1 ] || deny 'No se encontró el evento charger original.'
    [ "$TRANSITION" = 1 ] || deny 'No se encontró transición nativa explícita a late-init.'
    # If explicitly disabled, do not override the firmware's selected mode.
    case "$enabled" in 0|false|off|no) deny 'El firmware deshabilita la transición nativa de carga.';; esac
    say "READY=$READY"
    say "REMOVE_READY=$REMOVE_READY"
}
make_writable() {
    case ",$MODE," in
        *,rw,*) return 0;;
        *,ro,*)
            # Track the attempt before remount to restore even if the command reports failure.
            REMOUNTED=1
            mount -o remount,rw "$MNT" || fail 'No se pudo remontar en escritura.'
            mount_parse
            case ",$MODE," in *,rw,*) return 0;; esac
            fail 'No se confirmó el montaje en escritura.';;
        *) fail 'Modo de montaje no reconocido.';;
    esac
}
[ "$(id -u)" = 0 ] || fail 'Root no concedido.'
say 'ROOT=1'
case "$ACTION" in diagnose|enable|disable) :;; *) fail 'Acción no válida.';; esac
if [ "$ACTION" != diagnose ]; then
    # A root-owned lock serializes actions if the app was recreated.
    LOCK=/data/local/tmp/.migue-charger-boot-lock
    if ! mkdir -m 700 "$LOCK" 2>/dev/null; then
        LOCK=''
        fail 'Hay otra operación activa o un bloqueo pendiente.'
    fi
    trap finish EXIT
    trap 'exit 130' HUP INT TERM
fi
preflight
case "$ACTION" in
    diagnose) exit 0;;
    enable)
        [ "$READY" = 1 ] || fail 'El dispositivo no pasó las comprobaciones.'
        if owned; then say 'RESULT=already_enabled'; exit 0; fi
        [ ! -e "$TARGET" ] && [ ! -L "$TARGET" ] || fail 'Archivo reservado en conflicto.'
        make_writable
        TMP="$(mktemp "$DIR/.migue-charger-boot.XXXXXX")" || fail 'No se pudo crear archivo temporal.'
        printf '%s\n' "$PAYLOAD" > "$TMP" || fail 'No se pudo escribir la regla.'
        chown 0:0 "$TMP" && chmod 0644 "$TMP" || fail 'No se pudieron asignar permisos.'
        restorecon "$TMP" || fail 'No se pudo restaurar contexto SELinux.'
        ls -Z "$TMP" 2>/dev/null | grep -q 'u:object_r:system_file:s0' || fail 'Contexto SELinux no previsto.'
        printf '%s\n' "$PAYLOAD" | cmp -s - "$TMP" || fail 'Contenido temporal no verificado.'
        # Hard link: atomic creation; never overwrites existing init files.
        ln "$TMP" "$TARGET" || fail 'No se pudo instalar sin sobrescribir.'
        CREATED=1
        restorecon "$TARGET" || fail 'No se pudo etiquetar la regla.'
        ls -Z "$TARGET" 2>/dev/null | grep -q 'u:object_r:system_file:s0' || fail 'Contexto final inesperado.'
        owned || fail 'No se pudo confirmar la regla final.'
        rm -f "$TMP" || fail 'No se pudo limpiar el temporal.'
        TMP=''
        sync
        COMPLETE=1
        restore_mount || fail 'Regla instalada, pero no se restauró el montaje original. Revisá el diagnóstico.'
        say 'INSTALLED=1'
        say 'RESULT=enabled'
        ;;
    disable)
        [ "$REMOVE_READY" = 1 ] || fail 'La restauración no es segura en este montaje.'
        if [ ! -e "$TARGET" ] && [ ! -L "$TARGET" ]; then say 'RESULT=already_disabled'; exit 0; fi
        owned || fail 'No se eliminará un archivo ajeno o modificado.'
        make_writable
        owned || fail 'El archivo cambió durante la operación.'
        rm "$TARGET" || fail 'No se pudo retirar la regla.'
        [ ! -e "$TARGET" ] && [ ! -L "$TARGET" ] || fail 'No se confirmó la retirada.'
        sync
        restore_mount || fail 'Regla retirada, pero el montaje original no se restauró.'
        say 'INSTALLED=0'
        say 'RESULT=disabled'
        ;;
esac
