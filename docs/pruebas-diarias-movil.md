# Pruebas diarias del móvil con la APK de prueba

Objetivo: probar en cada sesión con APK nueva **flujos completos**, no piezas sueltas. Cubre las líneas TOR PARTIAL
del teléfono y el punto 5.3 de `aeria-contracts/release-checklist.md`.

**Reglas:** instala siempre el usuario, con `adb install -r` y nunca desinstalando (se perderían la identidad y la
evidencia). Las comprobaciones por USB son solo de lectura. Todo lo grabado va a **producción** si la W1 apunta allí.

## Antes de empezar

- [ ] APK de prueba instalada en el Redmi y en el Samsung. Anotar la versión (`versionName`).
- [ ] La W1 cargada (> 50 %) y con la app de la última candidata.
- [ ] Nexus con lo último desplegado. Sin esto, A3 y A4 no se pueden probar.
- [ ] Permisos concedidos: «Nearby devices» o «Location», notificaciones y ubicación.

## Flujos

| # | Flujo | Qué haces tú | Qué compruebo yo por USB | TOR / lista |
|---|---|---|---|---|
| A1 | **Turno y bodycam** | Desbloquear con el PIN, FIND BODYCAM, elegir la W1 | Sesión acreditada, enlace «canal cifrado», atadura registrada, AGTOKEN_OK | 5.3 |
| A2 | **SOS completo** | SOS desde la W1 y otro desde el móvil; ver el Live Map en el panel | SOS en el backend, vídeo y proxy subidos, aviso en el mapa y fin del SOS | 92 |
| A3 | **GPS de la bodycam** | Grabar en exterior 2-3 min; abrir el Live Map y Devices en el panel | `bodycam_position` en el latido y marcador de la bodycam con su antigüedad | 94, 231 |
| A4 | **Incidente de la bodycam** | Grabar 1 min y parar; abrir UPLOADS hasta DELIVERED; en INCIDENTS completar la ficha y guardar | PREPARING → UPLOADING n % → DELIVERED; la ficha aparece en el panel | 5.3 |
| A5 | **OPS en el móvil** | Abrir un incidente, foto, audio y testigo QR; cerrarlo y abrir su ficha | Subida al mismo origen y manifiesto. En producción no hay informe con IA ni botón GENERATE RMS DRAFT | 5.3 |
| A6 | **Directo a demanda** | Pedir el directo desde el Live Map del panel | La W1 emite y el panel lo ve | 5.3 |
| A7 | **Avisos de subida** | Quitar el Wi-Fi a la W1 durante una subida y devolverlo | RETRYING con aviso; después UPLOADING y el aviso desaparece | 5.3 |
| A8 | **Batería de la W1** | Grabar con la W1 por debajo del 25 % y sin cargar; enchufarla | WAITING FOR CHARGE con aviso; al enchufar, sigue subiendo | 5.3 |
| A9 | **Fin de turno** | Cerrar el turno | UNBIND, token retirado de la W1, bóveda cerrada | 5.3 |
| Z1 | **Directo por datos móviles** | Al final, cuando haya SIM: repetir A2 y A6 sin Wi-Fi | Calidad y cortes por datos | 89, 115, 229 |

## Filas TOR PARTIAL (encargo del 7-dic, rama `dev_production_noAIyet`)

Para cerrar cada fila hay que verlo en los aparatos y anotarlo (versión, hora y resultado) en el DEVLOG y en la matriz TOR.

### TOR 110, 94, 231 y 111: lo que el móvil cuenta de su bodycam

El móvil manda cada 30 s el latido (`POST /api/presence`). Con la W1 conectada por el canal cifrado añade:
`bwc_id`, `bodycam` (`connected`, `recording` o `disconnected`), `bodycam_position` (lat, lon, `age_s`, precisión)
y `bodycam_health` (batería, almacenamiento, cola de subidas y `age_s`). Los dos últimos solo salen con un STATUS
**cifrado**, de la **misma conexión** y de **menos de 10 min**. Si no, se omiten: es lo correcto, no un fallo.

1. Redmi con turno abierto y la W1 conectada (A1). En la barra de la W1, enlace con canal cifrado.
2. **110:** en el panel, Devices → la W1: batería, almacenamiento y subidas pendientes, con su antigüedad.
   Desenchufa la W1 o graba: en 30-60 s debe cambiar. Apaga el Bluetooth del móvil: el panel pasa a
   `disconnected` y, en menos de 10 min, deja de enseñar la salud como actual.
3. **94 y 231:** sal a exterior con la W1 (GPS con cielo abierto), espera 2-3 min. En el Live Map, el marcador de la
   bodycam aparte del del teléfono, con «hace N s». Aléjate unos 50 m con la W1 y el móvil: los dos marcadores se mueven.
4. **111 (quién emite cada directo):**
   - SOS desde la W1 (botón 133): en el panel, el directo sale con el nombre del agente y la unidad BWC-7D6F
     (`source=bodycam`, `bwc_id`, `uid` = 42111).
   - SOS desde el móvil: el mismo agente, con `source=phone` y el `device_id` del Redmi (DEV-C238FEFB).
   - Directo a demanda desde el Live Map: el panel lo pide para una unidad y ve quién emite (`uid` de la W1).
   Con dos directos a la vez (SOS del móvil más directo de la W1), cada uno debe llevar su emisor, sin cruzarse.
5. Por USB (lo hago yo): logcat `LatidoDePresencia` y la respuesta 200 de cada latido.

### TOR 186 y 93: PTT de punta a punta

Aparatos: **Redmi + W1** (agente A, emparejados) y **Samsung** sin bodycam (agente B, otra cuenta). Si el panel tiene
escucha de PTT, el supervisor delante del panel. Todos en la misma sala, pero con los volúmenes al máximo y separados
unos metros. Hay que oír cada mensaje **entero**, desde la primera palabra.

Reglas que se comprueban: suenan los aparatos ajenos y nunca los del que habla; un solo aparato por agente (con
bodycam conectada suena la bodycam y su móvil calla); el PTT no corta una grabación ni dispara SOS.

| Paso | Quién pulsa | Qué dice | Debe oírse en | NO debe oírse en | Además |
|---|---|---|---|---|---|
| P1 | B, botón PTT del Samsung (toque abre, toque cierra) | «Prueba uno, Samsung» | W1 (altavoz); panel si escucha | Redmi (A tiene bodycam: suena ella); Samsung | Banda con el nombre de B en el Redmi; luz del PTT en la W1 |
| P2 | A, F2 de la W1 | «Prueba dos, bodycam» | Samsung; panel | Redmi; W1 | Banda «bodycam» en el Samsung |
| P3 | A, PTT del Redmi | «Prueba tres, Redmi» | Samsung; panel | W1 (es de A); Redmi | |
| P4 | A graba un incidente en la W1 (134) y B repite P1 | «Prueba cuatro, grabando» | W1, sin cortar la grabación | Redmi | Luego, en el vídeo de la W1 se oye el mensaje y sigue el audio |
| P5 | B abre el PTT y, sin cerrarlo, A pulsa F2 | Los dos hablan | — | — | En el Samsung: tres pitidos y el botón en ámbar «… ALSO ON AIR» |
| P6 | A desconecta la W1 (Bluetooth del Redmi apagado) y B repite P1 | «Prueba seis» | Redmi (ya sin bodycam) | Samsung | |

**Arreglado en el móvil el 7-dic (sin probar en aparato):** el teléfono nunca suena su propia bodycam, aunque el
Bluetooth esté caído, y con la bodycam conectada calla todo el PTT y no pita, porque suena la W1. Al soltar la W1
vuelve a sonar él (P6). Un directo que el agente abre a propósito se oye siempre, salvo el de su propia cámara.
La otra mitad es de la W1: no debe sonar el PTT del teléfono de su agente (P3).

Por USB: `agoraapi.log` de cada móvil (anuncios `ptt_on` y `ptt_off`, suscripción al audio).
Si algo no suena, mira primero si ese aparato sigue en el canal (barra ONLINE).

### TOR 229 y 89: directo por datos móviles (4G)

No hace falta programar nada en el móvil: Agora, el latido y las subidas usan la red por defecto de Android. Nada
los ata a la wifi (la red de las gafas va aparte y no se impone al resto). Sin wifi, todo sale por la SIM.

Preparación:
- SIM con datos en el móvil que vaya a emitir y en el que vaya a mirar (o mirar desde el panel con la wifi de la oficina).
- **Coste:** el directo gasta datos de la SIM y los minutos de Agora. Además, **las subidas pendientes de vídeo también
  irán por datos**: antes de quitar la wifi, mira en UPLOADS que no haya nada grande pendiente.
- En el móvil: wifi APAGADA (no solo desconectada) y datos móviles encendidos. Ahorro de datos de Android
  desactivado para Aeria Nexus. En el Redmi, batería «Sin restricciones».

Pasos:
1. Comprueba la barra ONLINE con la wifi apagada.
2. SOS desde el móvil (A2) y directo a demanda (A6) desde el panel: anota el tiempo hasta ver imagen, la calidad
   y los cortes durante 2-3 min.
3. Camina 2-3 min con el directo abierto (cambio de antena): no debe caer, o debe volver solo en segundos.
4. La W1 no lleva SIM: su directo va por la wifi o el punto de acceso que tenga. Para probarla por datos, comparte
   la conexión del móvil (punto de acceso) y repite el SOS de la W1.
5. Por USB: `agoraapi.log` (red y calidad) y la respuesta de los latidos.

## Al acabar cada día

- Anotar en `DEVLOG.md` qué flujos pasaron, con la versión probada, y qué falló.
- Cambiar en `release-checklist.md` el estado de lo que quede cerrado.
- Lo que falle se arregla en una rama propia, nunca en main.
