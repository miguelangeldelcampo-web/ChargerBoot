#!/system/bin/sh
# Owner-user-only reversible package operations. Never uninstalls APKs or erases app data.
ACTION="${1:-scan}"
PKG="${2:-}"
EXPECTED="${3:-}"
fail(){ printf 'ERROR=%s\n' "$*"; exit 1; }
valid(){ printf '%s\n' "$1" | grep -Eq '^[A-Za-z_][A-Za-z0-9_]*(\.[A-Za-z_][A-Za-z0-9_]*)*$'; }
listed(){
    pm list packages -s "$1" --user 0 "$2" 2>/dev/null | grep -Fxq "package:$2"
}
system_package(){
    pm list packages -s --user 0 "$1" 2>/dev/null | grep -Fxq "package:$1"
}
package_state(){
    dumpsys package "$1" 2>/dev/null | awk '
        /^[[:space:]]*User 0:/ {
            for (i=1;i<=NF;i++) if ($i ~ /^enabled=[0-4]$/) {sub("enabled=","",$i); print $i; exit}
        }'
}
component_pkg(){
    # resolve-activity --brief and settings both report package/class; extract validated package only
    line="$(printf '%s\n' "$1" | grep -E '^[A-Za-z_][A-Za-z0-9_.]*/[A-Za-z_.$][A-Za-z0-9_.$]*$' | tail -n 1)"
    p="${line%%/*}"
    valid "$p" && [ "$p" != android ] && printf '%s\n' "$p"
}
get_roles(){
    HOME_PKG="$(component_pkg "$(cmd package resolve-activity --brief --user 0 -a android.intent.action.MAIN -c android.intent.category.HOME 2>/dev/null)")"
    IME_PKG="$(component_pkg "$(settings --user 0 get secure default_input_method 2>/dev/null)")"
    PHONE_PKG="$(component_pkg "$(cmd package resolve-activity --brief --user 0 -a android.intent.action.DIAL -d tel:555 2>/dev/null)")"
    SMS_PKG="$(component_pkg "$(cmd package resolve-activity --brief --user 0 -a android.intent.action.SENDTO -d smsto:555 2>/dev/null)")"
}
protected(){
    p="$1"
    case "$p" in
        android|ar.migue.chargerboot|com.android.systemui|com.android.settings|com.android.settings.intelligence|com.android.providers.*|com.android.permissioncontroller|com.google.android.permissioncontroller|com.android.packageinstaller|com.google.android.packageinstaller|com.android.phone|com.android.server.telecom|com.android.incallui|com.android.dialer|com.android.contacts|com.android.mms|com.android.emergency|com.android.shell|com.android.inputmethod.*|com.android.launcher*|com.android.bluetooth|com.android.networkstack*|com.android.nfc|com.android.keychain|com.android.vpndialogs|com.android.se|com.android.documentsui|com.google.android.documentsui|com.google.android.gms|com.google.android.gsf|com.android.vending|com.google.android.webview|com.android.webview|com.topjohnwu.magisk|com.sec.android.app.launcher|com.sec.android.app.keyboard|com.samsung.android.honeyboard|com.samsung.android.dialer|com.samsung.android.incallui|com.samsung.android.messaging|com.samsung.android.contacts|com.samsung.android.knox*|com.samsung.android.mdm*|com.sec.android.provider.*|com.samsung.android.providers.*|com.samsung.android.systemui|com.samsung.android.biometrics*|com.samsung.android.app.telephonyui|com.samsung.android.security*|com.samsung.android.fmm) return 0;;
    esac
    [ "$p" = "$HOME_PKG" ] || [ "$p" = "$IME_PKG" ] || [ "$p" = "$PHONE_PKG" ] || [ "$p" = "$SMS_PKG" ]
}
guard(){
    [ -n "$HOME_PKG" ] && [ -n "$IME_PKG" ] || fail 'No se pudo identificar launcher o teclado activo.'
    protected "$PKG" && fail 'Paquete protegido localmente o rol activo.'
    info="$(dumpsys package "$PKG" 2>/dev/null)"
    uid="$(printf '%s\n' "$info" | sed -n 's/^[[:space:]]*userId=\([0-9][0-9]*\).*$/\1/p' | head -n 1)"
    case "$uid" in ''|*[!0-9]*) fail 'No se pudo comprobar UID del paquete.';; esac
    [ "$uid" -ge 10000 ] || fail 'Paquete con UID reservado del sistema.'
    printf '%s\n' "$info" | grep -Eq '(^|[^[:alnum:]_])PERSISTENT([^[:alnum:]_]|$)' && fail 'Paquete persistente del sistema.'
    # Do not change packages that have device-policy components.
    policy="$(dumpsys device_policy 2>/dev/null)" || fail 'No se pudo consultar administración del dispositivo.'
    [ -n "$policy" ] || fail 'No se pudo consultar administración del dispositivo.'
    printf '%s\n' "$policy" | grep -Fq "$PKG/" && fail 'Paquete de administración del dispositivo.'
    return 0
}
[ "$(id -u)" = 0 ] || fail 'Root no concedido.'
[ "$(am get-current-user 2>/dev/null)" = 0 ] || fail 'Debloat solo admite el usuario principal (0) en primer plano.'
printf 'ROOT=1\nUSER=0\n'
get_roles
case "$ACTION" in
 scan)
    printf 'HOME=%s\nIME=%s\nPHONE=%s\nSMS=%s\n' "$HOME_PKG" "$IME_PKG" "$PHONE_PKG" "$SMS_PKG"
    [ -n "$HOME_PKG" ] && [ -n "$IME_PKG" ] && printf 'ROLES_OK=1\n'
    enabled="$(pm list packages -s -e --user 0)" || fail 'No se pudieron listar paquetes habilitados.'
    disabled="$(pm list packages -s -d --user 0)" || fail 'No se pudieron listar paquetes deshabilitados.'
    all_enabled="$(pm list packages -e --user 0)" || fail 'No se pudieron listar dependencias activas.'
    printf '%s\n' "$all_enabled" | while IFS= read -r line; do
        case "$line" in package:*) p="${line#package:}"; valid "$p" && printf 'ACTIVE|%s\n' "$p";; esac
    done
    for kind in enabled disabled; do
        case "$kind" in enabled) list="$enabled";; disabled) list="$disabled";; esac
        printf '%s\n' "$list" | while IFS= read -r line; do
            case "$line" in package:*) p="${line#package:}"; valid "$p" || continue
                blocked=0; protected "$p" && blocked=1
                printf 'PKG|%s|%s|%s\n' "$p" "$kind" "$blocked";;
            esac
        done
    done
    printf 'RESULT=scanned\n'
    ;;
 inspect|disable|restore)
    valid "$PKG" || fail 'Identificador de paquete inválido.'
    system_package "$PKG" || fail 'El paquete no es una app de sistema instalada del usuario 0.'
    state="$(package_state "$PKG")"
    case "$state" in 0|1|2|3|4) :;; *) fail 'No se pudo identificar el estado previo del paquete.';; esac
    printf 'STATE=%s\n' "$state"
    case "$ACTION" in
        inspect)
            guard
            case "$state" in 0|1) :;; *) fail 'Paquete ya deshabilitado; no se modificará.';; esac
            listed -e "$PKG" || fail 'Paquete no habilitado.'
            printf 'RESULT=inspected\n'
            ;;
        disable)
            guard
            case "$EXPECTED" in 0|1) :;; *) fail 'Estado previo inválido.';; esac
            [ "$state" = "$EXPECTED" ] && listed -e "$PKG" || fail 'El estado cambió desde el diagnóstico.'
            pm disable-user --user 0 "$PKG" || fail 'Android rechazó deshabilitar la aplicación.'
            [ "$(package_state "$PKG")" = 3 ] && listed -d "$PKG" || fail 'La deshabilitación no pudo verificarse.'
            printf 'RESULT=disabled\n'
            ;;
        restore)
            # Restore only the journaled state: default (0) or explicit enabled (1).
            case "$EXPECTED" in 0|1) :;; *) fail 'Estado original inválido.';; esac
            if [ "$state" = "$EXPECTED" ] && listed -e "$PKG"; then
                printf 'RESULT=already_restored\n'; exit 0
            fi
            [ "$state" = 3 ] || fail 'Estado cambiado fuera de Charger Boot. No se modificará.'
            if [ "$EXPECTED" = 0 ]; then pm default-state --user 0 "$PKG" || fail 'No se pudo restaurar estado predeterminado.'
            else pm enable --user 0 "$PKG" || fail 'No se pudo habilitar el paquete.'; fi
            [ "$(package_state "$PKG")" = "$EXPECTED" ] && listed -e "$PKG" || fail 'La restauración no pudo verificarse.'
            printf 'RESULT=restored\n'
            ;;
    esac
    ;;
 *) fail 'Acción no válida.';;
esac
