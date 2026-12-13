# Guía del usuario de ZoomArt

Para la **compilación de desarrollo actual 0.7.0**. Requiere Android 8.0 o posterior. Se recomienda un lápiz óptico sensible a la presión como un S Pen; el dibujo con el dedo puede activarse en Ajustes. Al acercar el S Pen sin tocar la pantalla se muestra una retícula de tamaño en tiempo real.

Abre la **Guía de uso** desde la pantalla de título para leer estas instrucciones sin conexión en **inglés**, **español**, **francés** o **árabe**. Usa **Temas** para saltar a una sección y **Atrás** para volver a la bienvenida.

## Tu primer dibujo

1. Abre **ZoomArt**. Pulsa **Empezar nuevo** en la pantalla inicial. Si ya existe una sesión, confirma solo después de leer el aviso de copia de seguridad.
2. Toca **Herramientas rápidas** en la barra superior para elegir entre pinceles **Recientes y frecuentes** o tus **Favoritos fijados**, o usa las categorías de la **Paleta izquierda** (**Lápiz**, **Copic**, **Pintura**, **Difuminar**, **Estudio**) para explorar los 25 preajustes.
3. Dibuja con el lápiz. Usa un dedo para desplazar y dos dedos para pellizcar/hacer zoom (o dos dedos para navegar si el dibujo con dedo está activado).
4. Arrastra el **Brush Puck** horizontalmente para ajustar el tamaño o verticalmente para la opacidad, o toca el centro para ejecutar tu acción rápida configurada (alternar Borrador por defecto).
5. Desliza el sector **Archivo** en la **Laguna** para guardar la sesión actual, abre **Tu estudio → Guardar copia** para guardar un punto de control con nombre y luego toca la tarjeta de ese proyecto en **Tu estudio** para abrir su menú y elegir **Exportar archivo portátil** (archivo `.zoomart`).

## Espacio de trabajo híbrido y personalización de barras (HUD)

- **Barra flotante superior (personalizable):** Incluye por defecto **Ocultar/Mostrar herramientas**, **Herramientas rápidas**, **Deshacer**, **Rehacer**, **Seleccionar**, **Capas**, **Eliminar** contextual (visible en modo Selección) y **Más**. En pantallas compactas o divididas se desplaza suavemente sin recortar botones.
- **Panel de Herramientas rápidas y Favoritos:** Toca **Herramientas rápidas** en la barra superior para ver tus **Favoritos fijados** (fija con ☆/★, reordena arrastrando `≡` o con ↑/↓) y los **Recientes y frecuentes** ordenados por frecuencia y decaimiento temporal (**4 a 8** herramientas configurables con −/+), además de acceso directo a **Editar / Brush Studio** y al engranaje de personalización.
- **Personalización completa del HUD:** Disponible desde **Ajustes → Personalizar barras y HUD**, **Más → Personalizar**, el icono de engranaje en Herramientas rápidas o pulsación larga en la barra/paleta. Personaliza **Barra superior**, **Paleta izquierda**, **Laguna** y **Brush Puck** (colocación en **HUD**, **Modal** u **Oculto** con protección antibloqueo, reordenación arrastrando o con ↑/↓, acción central del Puck y botón **Restablecer** por pestaña o global).
- **Laguna radial de esquina, Paleta izquierda móvil y Brush Puck dual:** La Laguna ofrece 6 sectores táctiles y por gesto de lanzamiento rápido (reflejable a la derecha para zurdos en Ajustes); la **Paleta izquierda** puede arrastrarse desde su asa superior a cualquier lugar de la ventana (conservando su posición), y el Brush Puck dual permite ajustar tamaño, opacidad, tono/saturación/luminancia y reubicarse por toda la pantalla.

## Navegar, dibujar y límites de zoom profundo

| Entrada | Comportamiento por defecto |
|---|---|
| Arrastre con lápiz | Dibuja o edita según la herramienta activa usando presión, inclinación, acimut y velocidad. |
| Lápiz suspendido (S Pen) | Muestra una retícula precisa con el tamaño actual de pincel o borrador. |
| Un dedo / Dos dedos | Un dedo desplaza; dos dedos hacen zoom y rotación (si el dedo dibuja, dos dedos navegan). |
| Mantener pulsado con lápiz | Coloca un marcador de posición y profundidad en el lienzo. |

ZoomArt utiliza marcos locales anidados (`LevelTree` / `Camera`) con recorridos iterativos y mosaicos asíncronos de `512×512` (`RetainedTileCache`). Al hacer zoom rápido entre escalas, compone al instante mosaicos de respaldo reescalados mientras rasteriza en segundo plano y precalienta niveles adyacentes en reposo. A aumentos extremos, el indicador muestra notación científica limpia y avisos no destructivos antes de alcanzar los límites de seguridad (4.096 niveles, profundidad 512, 200.000 objetos, 1.000.000 puntos).

## Estudio de pinceles, guías, simetría y capas

Abre **Custom Brush Studio** para ajustar 4 pestañas (**Propiedades**, **Textura** con 5 granos sin costura, **Dinámica** con curvas Bezier interactivas y **Mezcla húmeda** con modo **Glaseado Copic** y jitter HSB), probar trazos en el bloc integrado o importar/exportar JSON. Las **Guías de dibujo** (regla, elipse, curva francesa, cuadrícula de perspectiva), **Simetría radial (hasta 16 ejes)**, **Trazo predictivo (niveles 1–5)** y **Relleno por inundación** trabajan directamente en coordenadas de zoom infinito. El **Panel de capas** ofrece 11 modos de fusión, **Bloqueo alfa**, **Máscara de recorte** y vistas previas en miniatura.

## Guardar, reabrir, respaldar y exportar

La sesión activa guarda incrementos seguros ante cierres (`SessionJournal`) y puntos de control atómicos. Tras guardar manualmente por primera vez (con **Tu estudio → Guardar copia** o Laguna **Archivo → Guardar sesión**) o al abrir un dibujo desde **Tu estudio**, el autoguardado de 15 s sigue actualizando esa misma ubicación para no perder cambios; **Empezar nuevo** desvincula el proyecto anterior. Desde **Tu estudio** puedes abrir, renombrar, duplicar, enviar a la papelera, exportar/importar archivos portables `.zoomart` en segundo plano o pulsar **Limpiar sin usar**. **Más → PNG** exporta vistas o el dibujo completo de forma síncrona exacta, y **Más → Vídeo** genera recorridos MP4 entre marcadores.

## Ajustes, accesibilidad y resolución de problemas

ZoomArt adapta automáticamente barras y paneles a tabletas, teléfonos compactos, pantalla dividida, texto al 200 %, TalkBack y diseños RTL, responde a señales de memoria baja (`onTrimMemory`) y conserva la configuración de barras al reiniciar o rotar la pantalla. Si alguna herramienta se ocultó, restaúrala en **Personalizar barras y HUD**.
