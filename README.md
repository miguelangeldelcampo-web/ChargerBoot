# Charger Boot 1.1.0

**Android root utility — automatic power-on when a charger is connected, plus reversible Android debloat using Universal Android Debloater Next Generation.**

[Descargar APK v1.1.0](downloads/ChargerBoot_v1.1.0.apk) · [Download APK (raw)](https://raw.githubusercontent.com/miguelangeldelcampo-web/ChargerBoot/main/downloads/ChargerBoot_v1.1.0.apk)

Aplicación Android nativa sin servicios root residentes; el permiso de Internet se usa solamente para descargar el catálogo UAD, orientada al Samsung Galaxy A10 **SM-A105** con Android 11 (API 30) y root. La APK admite Android 8+ para diagnóstico, pero el cambio se limita al modelo y versión indicados.

## Instalación y uso

1. Instalá la APK firmada. Permití la instalación desde la fuente elegida si Android lo solicita.
2. Abrí **Charger Boot** y presioná **Ejecutar diagnóstico root**. Concedé permisos root en tu gestor (p. ej. Magisk).
3. Revisá el resultado. Si dice **Candidato compatible**, asegurate de tener un respaldo del firmware exacto, saber entrar a recovery y tener al menos 40% de batería antes de presionar **Activar encendido al cargar**.
4. Si dice **Modificación bloqueada**, no fuerces nada: copiá o compartí el informe para analizar la ruta de arranque particular de tu firmware.
5. Si la regla quedó instalada, desconectá el cable y seleccioná **Preparar prueba física**. Apagá normalmente el equipo, esperá 20 segundos y conectá el cargador sin presionar encendido. Esperá hasta dos minutos.
6. Si arrancó Android por sí solo, volvé a abrir la app, ejecutá diagnóstico y registrá **que encendió**. Si solo mostró la batería, encendelo con el botón, diagnosticá, registrá **que no encendió** y retirá la regla.
7. Si querés volver al comportamiento original, ejecutá **Desactivar y restaurar**, y repetí un apagado normal. La regla se carga en el siguiente arranque; retirarla no modifica las acciones ya analizadas por init durante el arranque actual.

## Qué cambia realmente

Si el diagnóstico verifica una configuración candidata, la operación añade únicamente:

```text
/system/etc/init/zz_migue_charger_boot.rc
```

Contenido:

```rc
# Charger Boot by Migue / v1
on charger
    setprop sys.boot_from_charger_mode 1
```

En AOSP Android 11, la propiedad puede disparar la transición de init desde la clase charger a late-init. La aplicación busca esa transición explícita en la configuración instalada y no procede si el firmware declara que la continuación nativa está deshabilitada. Es una indicación estática, no una garantía de que la configuración se importe en modo de carga ni de que Samsung complete el arranque.

La APK solicita root, consulta el espacio de montaje, el estado de verificación, tipo de almacenamiento, capacidad de batería actual, ejecutables LPM, versión del dispositivo y disparadores init. Solo modifica una partición ext4 física identificada, con un estado de desbloqueo confirmado y sin modo de verificación activo conocido. Si la partición está en RO, intenta un remount temporal y procura restaurar RO. No ejecuta comandos para desactivar AVB, no altera SELinux, no modifica boot/recovery/vbmeta, no reemplaza binarios LPM y no instala módulos Magisk. El archivo se crea mediante un enlace atómico que no sobrescribe archivos existentes; se comprueba contenido, propietario/permisos de creación y etiqueta SELinux. La restauración únicamente elimina el archivo propio si su contenido coincide exactamente.

## Riesgos y limitaciones

- **La compatibilidad depende del firmware; no se garantiza para todos los dispositivos.** No hay conexión USB/ADB a tu teléfono en el entorno que generó la APK. Este proyecto no afirma que Galaxy A10 SM-A105 con cualquier firmware arranque automáticamente.
- El método no actúa si el firmware utiliza otro mecanismo de LPM, si no importa el archivo en esa etapa, si utiliza un sistema EROFS, si el sistema es de tipo dm/mapper o si la verificación impide la escritura. En esos casos el informe es el entregable de diagnóstico, no una activación.
- La app no puede ejecutarse estando Android apagado; la regla la interpreta init y necesita ser accesible antes de arrancar Android. Un módulo Magisk convencional no basta si /data no se monta durante el modo charger.
- El requisito de 40% es una condición para una **prueba manual inicial**; la regla no implementa un umbral de carga en el arranque real. No pruebes descargando la batería a cero. La lógica oficial del firmware controla la posibilidad física de arranque.
- Cualquier cambio persistente en el sistema puede ocasionar problemas de arranque. No hay modificación automática al instalar la APK. La activación requiere confirmación explícita.
- En una situación de error, no repitas una escritura hasta verificar de nuevo el estado. Si Android no inicia, usá recovery previamente comprobado o el respaldo del firmware exacto. En recovery, después de confirmar el punto de montaje real y que el archivo coincide con el contenido anterior, eliminá **solo** la regla propia (puede aparecer bajo `/system_root/system/etc/init/` en equipos system-as-root). Si el sistema no permite escribir, no fuerces la desactivación de la protección; restaurá con el procedimiento de recuperación correspondiente a ese firmware.
- La APK v1.1.0 está firmada con el mismo certificado que la v1.0.0, con applicationId idéntico y versionCode superior para actualización directa. El proyecto fuente no contiene la clave privada; una compilación propia puede tener otra firma. Retirá primero las reglas y restaurá los paquetes gestionados antes de desinstalar.

## Compatibilidad del montaje raíz

La versión 1.1.0 reconoce el alias de montaje `/dev/root` cuando pertenece al montaje raíz y conserva la comprobación física por major:minor, ext4, desbloqueo y ausencia de verificación activa conocida. La lógica fue comprobada mediante pruebas simuladas. No se garantiza el remount real ni el encendido en todos los firmwares.

## Debloat de Android (nuevo en v1.1.0)

- Catálogo oficial UAD NG incluido, sin cambios: 5425 paquetes (blob Git SHA-1 `8a0924f6a69abcdac710e8c0264e158746799a83`, consulta 29/12/2026).
- Descarga por HTTPS de la URL fija del repositorio: https://raw.githubusercontent.com/Universal-Debloater-Alliance/universal-android-debloater-next-generation/main/resources/assets/uad_lists.json
- Actualización periódica con JobScheduler (cada 7 días por defecto; permite 1, 7, 30 días o solo manual). También comprueba si está vencido al entrar a Debloat; botón para actualizar ahora. Android puede retrasar el job por batería, red o restricciones de segundo plano. No se envía el listado de paquetes del teléfono a GitHub.
- Validación del JSON, límite de tamaño de 8 MiB, esquema de categorías y nombres, caché atómica, ETag y alternativa offline incluida. Un error conserva el último catálogo válido.
- Escaneo root de apps de sistema del usuario principal (0). Busca por nombre o identificador y filtra recomendaciones, riesgos, estado instalado y restauración.
- Las categorías Advanced, Expert, Unsafe y desconocidos son consultables, no modificables; solo Recommended puede seleccionarse, y además comprueba dependencias UAD habilitadas, paquetes protegidos, launcher y teclado activos, dialer/SMS activos si se identifican, UID reservado, persistencia y administración del dispositivo.
- Selección por lote de un máximo de 20; cada app es revalidada y requiere confirmación. Nunca se hace debloat por actualizar el catálogo.
- Se usa `pm disable-user --user 0`, no se desinstala APK ni se limpian datos. Antes de la operación se registra en almacenamiento privado el estado exacto del paquete (0 predeterminado o 1 habilitado). Se restaura con `pm default-state` o `pm enable` según corresponda y se verifica el resultado. Si un estado cambia fuera de la app, la restauración no lo sobrescribe.
- El registro permite restaurar incluso un paquete que cambió de clasificación o desapareció del catálogo. No borres datos ni desinstales Charger Boot antes de restaurar; el historial permite copiar el registro y estados previos.
- Un paquete Recommended puede afectar funciones de tu firmware. Probá pocos cambios por vez y conservá un respaldo. Deshabilitar no garantiza recuperar espacio físico de /system.

### Uso

Abrí **Debloat de Android** desde la pantalla principal. Actualizá el catálogo si querés y ejecutá **Escanear aplicaciones root**. Seleccioná las recomendaciones que realmente no necesitás, revisá los detalles y confirmá. Usá **Restaurar…** para revertir las modificaciones propias. El catálogo completo contiene entradas para muchos fabricantes, el escaneo muestra solo apps de sistema realmente presentes en el dispositivo.

### Licencia y origen

Universal Android Debloater Next Generation (Universal-Debloater-Alliance), GPL-3.0. La copia sin modificaciones de `uad_lists.json`, sus metadatos de origen y licencia GPL-3.0 están en `app/src/main/assets/uad/`. Se entrega también todo el código fuente de la integración. No se incorpora código del ejecutable UAD NG.

## Desarrollo

Abrí esta carpeta como proyecto en Android Studio. JDK 17 o compatible, Android SDK 35, Gradle 8.9, Android Gradle Plugin 8.7.3. Java nativo, sin dependencias externas de ejecución.

- `app/src/main/java/ar/migue/chargerboot/MainActivity.java`: interfaz, permisos root, ejecución del diagnóstico, informe y prueba física.
- `app/src/main/assets/control.sh`: diagnóstico, preflight, activación y restauración.
- `tests/test_control.py`: 16 pruebas de integración de la lógica shell en un sistema de archivos temporal; todos los comandos privilegiados son simulados.
- `tests/test_debloat.py`: 20 pruebas de integración en un gestor de paquetes simulado.
- `tests/CatalogTest.java`: 12 comprobaciones del parser y reglas del catálogo en JVM, utilizando org.json 20240303 para el entorno de prueba.
- `DebloatActivity.java`, `DebloatRoot.java`, `CatalogData.java`, `CatalogStore.java`, `CatalogUpdateJob.java` y `debloat.sh`: nueva sección debloat, actualización, escaneo, selección y restauración.
- `build-apk.sh`: compilación y firma manual usando aapt2, D8, zipalign y apksigner (la misma vía usada para el APK entregado). Variables de entorno para SDK y clave de firma: no contiene credenciales.
- `VERIFICACION.txt`: resultados de pruebas, empaquetado, firma y SHA-256.

Para repetir las pruebas shell: `python3 tests/test_control.py` y `python3 tests/test_debloat.py`. Las comprobaciones del catálogo se pueden ejecutar en JVM compilando CatalogData.java y tests/CatalogTest.java con org.json 20240303 en el classpath, luego invocando ar.migue.chargerboot.CatalogTest con el archivo JSON de assets como argumento. Para compilar desde Android Studio: Sync Project y Build > Build Bundle(s) / APK(s) > Build APK(s). El proyecto incluye Gradle Wrapper; requiere descargar dependencias de compilación si no están en caché. No se ejecutó una compilación Gradle: se compiló el APK con herramientas oficiales Android SDK y ECJ.

## Referencias

- Android 11 init language: https://android.googlesource.com/platform/system/core/+/refs/heads/android11-release/init/README.md
- Android 11 init.rc: https://android.googlesource.com/platform/system/core/+/refs/heads/android11-release/rootdir/init.rc
- Android 11 charger: https://android.googlesource.com/platform/system/core/+/refs/tags/android-11.0.0_r41/healthd/healthd_mode_charger.cpp
- Magisk developer guides: https://topjohnwu.github.io/Magisk/guides.html

## Descargas y código fuente

El APK firmado está en `downloads/`. El repositorio contiene el proyecto de Android Studio y sus pruebas. La clave privada de firma no se distribuye. El catálogo UAD incluido conserva su licencia GPL-3.0 y atribución original.
