# ColorOS 17 Lock Bar v3.0 — Honor MagicOS 11 Official Liquid Glass Edition

Esta versión mantiene **todos los efectos visuales (blur real en tiempo real, transparencias, refracción, luces, colores dinámicos y transiciones con blur como en el video)** integrados mediante la **API oficial de Liquid Glass de Honor** (`com.hihonor.uikit.transparency.api`).

## API oficial de Honor integrada

Documentación oficial: `https://developer.honor.com/cn/docs/translucent/reference/api-reference`

- `HnVisualEffectLayout`: contenedor nativo que **desenfoca y refracta los píxeles reales detrás de la cápsula y de cada tarjeta** manteniendo el texto e iconos nítidos.
- `HnGlassEffect(HnMaterialType.LIQUID_GLASS, HnSceneType.IMMERSIVE)`: material de cristal líquido oficial de MagicOS 11, con `setInteractive(true)` y `setFollowSystemSettings(true)` (obedece el control de transparencia de *Ajustes > Pantalla > Transparencia*).
- `HnGradientBlurEffect(HnBlurGradientBlurDirection.BOTTOM_TO_TOP)`: desenfoque progresivo en el overlay expandido.
- `IColorChangedReceiver`: cambia automáticamente el contraste de texto/iconos según la luminancia real del fondo.
- Respaldo automático con `ViewRootImpl.createBackgroundBlurDrawable()` (Android 12+) para blur real detrás de la vista cuando se ejecuta fuera del ClassLoader de Honor.

## Animaciones y transiciones fluidas con blur

1. **Cambio entre ítems de la cápsula**: `RenderEffect` anima un *blur-morph* (`0 -> peak -> 0`) mientras intercambia el icono y texto, igual que en el video de ColorOS 17.
2. **Expansión / colapso de tarjetas y reproductor MagicOS 11**: el fondo de carátula/mapa y el mazo de tarjetas animan simultáneamente el radio de desenfoque, escala y traslación.
3. **Arrastre hacia abajo en vivo**: el radio de blur sigue la posición exacta del dedo antes de colapsar hacia la cápsula inferior.
4. **Luminous Glow + Chasing Light + Flexible Feedback**: brillo radial táctil, barra luminosa animada y físicas de resorte (`SpringAnimation`) con respuesta háptica.

## Compilar el APK instalable (sin PC, en 2 minutos)

1. Crea un repositorio en GitHub y sube el contenido de esta carpeta (incluyendo `.github/workflows/build-apk.yml`).
2. Ve a la pestaña **Actions → Build Vector APK (ColorOS 17 Lock Bar) → Run workflow**.
3. Al finalizar, descarga el artefacto **`ColorOS17LockBar-MagicOS11-Vector-v3.1`** (`app-debug.apk`).
4. Instálalo en tu Honor con **MagicOS 11** + **Vector 2.2+**, activa el módulo y marca los ámbitos **`com.android.systemui`** y **`system` (System Framework)**.
