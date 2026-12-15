# HyperOS 4: tarjeta Liquid Glass en la pantalla de bloqueo

En HyperOS 4 (probado en POCO X8 Pro, OS4.0.3.0.XPJMIXM, Android 17, build internacional) una
notificación Focus puede llevar, además de la isla, una **tarjeta de vidrio** fija en la parte de arriba
de la pantalla de bloqueo (la misma sección del temporizador del reloj), en el panel y en el AOD. A
diferencia de las notificaciones normales, no se oculta después de verla: se queda mientras exista.

El informe completo de la ingeniería inversa, con clases y capturas, está fuera del repo, en
`..\hyperos-focus-lab\HALLAZGOS.md` (y las capturas en `..\hyperos-focus-lab\shots\`).

## Qué clave decide la tarjeta

Una sola: **`param_v2.isShowNotification`** dentro de `miui.focus.param`. El plugin de SystemUI
(`miui.systemui.notification.focus.FocusNotifPreHandler`) hace:

```java
if (jSONObject == null || jSONObject.optBoolean("isShowNotification", true)) {
    inflateNotificationViews(...);          // tarjeta
} else {
    clearFocusNotificationContent(...);      // solo isla
}
...
bundle.putBoolean("show_notification",
    (param_island == null || param_island.optInt("islandProperty", -1) != 0) ? isShowNotification : false);
```

`jSONObject` es `param_v2`. La `isShowNotification` que HyperIsland ToolKit escribe en la raíz del JSON
no la lee nadie, así que `IslandPoster.focusParam()` la quita de la raíz y la escribe en `param_v2`.
`param_island.islandProperty == 0` también quitaría la tarjeta: se fuerza a `1`.

No existe una clave «solo bloqueo»: la tarjeta sale en el bloqueo y en el panel a la vez.

## Por qué hay un receptor de bloqueo y desbloqueo

Cambiar `isShowNotification` en caliente (mismo id) es asimétrico:

| Cambio | Cómo | Resultado |
|---|---|---|
| `false → true` | actualización normal (`notify` mismo id) | la tarjeta aparece |
| `true → false` | actualización normal | **la tarjeta se queda**, solo cambia el texto |
| `true → false` | `cancel(id)` y volver a publicar | la tarjeta se va; la isla parpadea una vez |

Con «Mantener la tarjeta en el panel al desbloquear» apagado, `IslandBridgeService` registra en
tiempo de ejecución (no se pueden declarar en el manifiesto) `SCREEN_OFF`, `SCREEN_ON` y
`USER_PRESENT`:

- `SCREEN_OFF`: se va a bloquear. `IslandPoster.refreshCards(locked = true)` republica en sitio las
  islas sin tarjeta para que la ganen.
- `USER_PRESENT` (o `SCREEN_ON` sin bloqueo, si el bloqueo tenía retraso): `refreshCards(false)` hace
  `cancel` + republicar sin tarjeta. El servicio anota esos ids en `ourCancels` para no tomarlo como
  un descarte del usuario.
- Las republicaciones por bloqueo van con `islandFirstFloat=false` y `enableFloat=false` para que la
  isla no se despliegue.
- Los eventos llegan en orden al hilo principal: tras bloquear y desbloquear rápido gana el último.
- `IslandPoster` recuerda el último estado de bloqueo que le dio el servicio, porque entre apagar la
  pantalla y que el bloqueo se active `isKeyguardLocked` aún es `false`.

Si el ajuste está encendido no cambia nada al bloquear: la tarjeta siempre va.

## Borrado automático y actualización en sitio

- `param_v2.timeout` está en **minutos**. SystemUI (`MiuiTimeoutCoordinator`) cancela la notificación
  por su cuenta aunque nuestro proceso esté muerto. Por defecto son 720 (12 h); un valor negativo son
  5 s. Es la red de seguridad contra tarjetas huérfanas: `IslandSpec.safetyTimeoutMin` (llamadas y
  cronómetros 240, Uber 180, pedidos 150, transferencias 60, isla de prueba 1). Cada actualización lo
  reinicia.
- El `setTimeoutAfter` de Android (`autoDismissMs`) sigue igual; el timeout de MIUI es solo la red.
- `param_v2.updatable = true` quita `FLAG_AUTO_CANCEL` y deja actualizar título y progreso en la
  tarjeta del bloqueo sin recrearla.
- AOD: `param_v2.aodTitle` (el texto de la pastilla o el título) y `param_v2.aodPic`
  (`miui.focus.pic_avatar`).

## Quién no lleva tarjeta

Todo vive en `island/LockscreenPolicy.kt`:

- `NO_LOCKSCREEN_CARD = setOf("com.spotify.music")`: SystemUI ya le da a Spotify su tarjeta de música.
- Defensa extra: ninguna notificación de origen `CATEGORY_TRANSPORT` o con `MediaStyle` lleva tarjeta,
  para que un bridge futuro o genérico no duplique una tarjeta de música.
- Ajustes: «Tarjeta en la pantalla de bloqueo» (`lockscreen_cards`) y, por app,
  `Settings.isLockscreenCardEnabled(pkg)` (`lock_<paquete>`; todavía sin interruptor en la pantalla).

## Cómo probar por ADB

Compilar (la `&` de la ruta rompe `gradlew.bat`):

```powershell
java -classpath gradle\wrapper\gradle-wrapper.jar org.gradle.wrapper.GradleWrapperMain -p "<ruta del repo>" :app:assembleRelease
adb -s <serial> install -r app\build\outputs\apk\release\app-release.apk
```

La instalada es la release firmada; `assembleDebug` instala aparte como `.debug`.

- Lanzar una isla: botón «Probar una isla» (20 s, red de seguridad de 1 min).
- Bloquear y capturar: `adb shell input keyevent KEYCODE_SLEEP`, esperar 4 s, `KEYCODE_WAKEUP`,
  esperar 2 s, `adb shell screencap -p /sdcard/s.png` y `adb pull`. No desbloquear por ADB.
- ¿Ganó tarjeta?: `adb shell settings get secure focus_notifs` (las de solo isla no salen).
- Logcat: `adb logcat -s FocusPlugin DynamicIslandWindowViewImpl NotificationContainerViewModel`;
  buscar `onAuthSuccess`, `onInflateSuccess` y `focusNotifCount=`.

Casos mínimos: (a) isla nueva con el teléfono bloqueado → tarjeta; (b) desbloquear y volver a
bloquear → la tarjeta sigue; (c) con el ajuste del panel apagado, al desbloquear la tarjeta se va del
panel y queda la isla; (d) la app de origen retira su notificación → la tarjeta se va; (e) una isla con `timeout` corto
desaparece sola al cumplirse aunque la app no la cancele (probado con `timeout: 1`: se fue entre 54 y
64 s); (f) Spotify sonando → solo su tarjeta de música.

Ojo con (e): `am force-stop` no sirve para probarlo, porque Android borra al instante las
notificaciones de una app detenida y el listener se vuelve a levantar solo.

Una release compilada en local sale como 0.0.1 y Android no la instala encima de una versión mayor:
compila con `APP_VERSION_NAME=<versión>`.
