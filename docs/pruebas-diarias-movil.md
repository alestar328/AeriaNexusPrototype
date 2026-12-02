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
| A5 | **OPS en el móvil** | Abrir un incidente, foto, audio y testigo QR; cerrarlo y abrir el borrador | Subida al mismo origen, manifiesto y borrador | 5.3 |
| A6 | **Directo a demanda** | Pedir el directo desde el Live Map del panel | La W1 emite y el panel lo ve | 5.3 |
| A7 | **Avisos de subida** | Quitar el Wi-Fi a la W1 durante una subida y devolverlo | RETRYING con aviso; después UPLOADING y el aviso desaparece | 5.3 |
| A8 | **Batería de la W1** | Grabar con la W1 por debajo del 25 % y sin cargar; enchufarla | WAITING FOR CHARGE con aviso; al enchufar, sigue subiendo | 5.3 |
| A9 | **Fin de turno** | Cerrar el turno | UNBIND, token retirado de la W1, bóveda cerrada | 5.3 |
| Z1 | **Directo por datos móviles** | Al final, cuando haya SIM: repetir A2 y A6 sin Wi-Fi | Calidad y cortes por datos | 89, 115, 229 |

## Al acabar cada día

- Anotar en `DEVLOG.md` qué flujos pasaron, con la versión probada, y qué falló.
- Cambiar en `release-checklist.md` el estado de lo que quede cerrado.
- Lo que falle se arregla en una rama propia, nunca en main.
