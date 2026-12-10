# FINSDroid Link

App Android de demostración para comunicarse con **PLC OMRON** (series CP1, CP2E, CJ, CS) por **Ethernet o Wi-Fi** mediante el protocolo **FINS**. Escrita desde cero en Kotlin, sin librerías externas de comunicación.

[English version](README.md)

> OMRON es una marca registrada de OMRON Corporation. Este proyecto no está afiliado ni respaldado por OMRON.

## Funciones

- **FINS/TCP** (con intercambio de nodos) y **FINS/UDP**
- **Leer y escribir** palabras y bits en las áreas CIO, W, H, A y D (`D100`, `W10.05`, `CIO0.01`…)
- Valores en decimal, decimal con signo, hexadecimal o binario
- **Tabla de monitorización**: lista de direcciones que se refresca cada *n* ms; pulsa un bit para invertirlo o una palabra para escribirla
- **Registro de tramas**: cada trama FINS enviada y recibida, en hexadecimal; útil para aprender el protocolo o depurar un PLC
- **Información del PLC**: modelo y versión (05 01), modo RUN/MONITOR/PROGRAM (06 01) y reloj (07 01)
- **Simulador integrado**: un PLC en memoria que responde con tramas FINS reales, para probar la app sin hardware
- **Elección de red**: fuerza el adaptador USB-Ethernet aunque haya Wi-Fi (si no, Android usa la red por defecto)
- Inglés y español

## Requisitos

- Android 7.0 (API 24) o superior
- Un PLC con Ethernet y FINS activo, accesible desde el móvil o la tablet (ver [Conexión con el PLC](#conexión-con-el-plc))

## Conexión con el PLC

El dispositivo necesita una IPv4 en la subred del PLC (p. ej. PLC `192.168.250.1`, dispositivo `192.168.250.10`). Cómo conseguirla depende del dispositivo:

| Opción | Funciona con | Notas |
|--------|--------------|-------|
| **Wi-Fi** en la red del PLC | Cualquier dispositivo | La más sencilla. El PLC tiene que estar en una red con punto de acceso Wi-Fi (o un router pequeño conectado al PLC). Si no hay DHCP, pon IP fija en la red Wi-Fi. |
| **Adaptador USB-Ethernet con IP fija** | Dispositivos cuyos ajustes de Ethernet permiten IP fija: móviles y tablets Samsung, muchas tablets | Cable directo al PLC. En Samsung: **desactiva** el interruptor de Ethernet, entra en *Configurar dispositivo Ethernet*, pon la IP fija y guarda, y vuelve a activar Ethernet. |
| **Adaptador USB-Ethernet + router con DHCP** | Cualquier dispositivo, también móviles sin IP fija (Pixel, Xiaomi…) | Pon un router pequeño o de viaje entre el dispositivo y el PLC, con DHCP repartiendo direcciones de la subred del PLC. |
| Adaptador USB-Ethernet directo, sin DHCP | ❌ La mayoría de móviles | Android de serie solo admite DHCP en Ethernet. El PLC no tiene servidor DHCP, así que el adaptador nunca recibe IP. |

En la app, **Auto** usa el adaptador Ethernet solo si tiene IPv4 y, si no, la red por defecto (normalmente Wi-Fi). Con **Ethernet** se fuerza el cable aunque haya Wi-Fi, y si el adaptador no tiene IP la app lo indica con un error.

Una app no puede poner ella misma la IP del Ethernet: Android lo reserva a apps del sistema y herramientas de gestión de dispositivos.

## Uso

1. Pestaña **Conexión**: elige *Simulador*, *FINS/TCP* o *FINS/UDP*, escribe la IP del PLC (puerto 9600 por defecto) y pulsa **Conectar**.
2. Pestaña **Leer/Escribir**: escribe una dirección y el número de palabras y pulsa **Leer**. Para escribir, dirección y valor.
3. Pestaña **Monitor**: añade direcciones y activa el **Refresco automático**.
4. Pestaña **Tramas**: el tráfico en bruto.

Direcciones: `D100`, `DM100`, `W10`, `H5`, `A448`, `CIO0` o solo `0`. Bits: `W10.05`, `CIO0.01`, `D100.15`.
Valores: `123`, `-5`, `0x1F`, `#1F`, `0b1010`; varias palabras: `1,2,3`; bits: `1`/`0`, `on`/`off`.

### Nodos FINS

- **FINS/TCP**: deja vacío el nodo local. El móvil pide al PLC que le asigne uno y el PLC responde con el suyo.
- **FINS/UDP**: por defecto el nodo del PLC es el último número de su IP y el nodo local, el último número de la IP del móvil. El PLC tiene que poder responder a la IP del móvil: revisa en CX-Programmer / Sysmac Studio el método de conversión de direcciones FINS del puerto Ethernet (p. ej. generación automática).

## Cómo funciona FINS (resumen)

Cada comando es una trama FINS:

```
ICF RSV GCT DNA DA1 DA2 SNA SA1 SA2 SID | MRC SRC | parámetros
80  00  02  00  01  00  00  0A  00  00  | 01  01  | 82 0064 00 0001
                ^nodo PLC   ^nodo local ^SID ^leer   ^DM ^100   ^1 palabra
```

La respuesta repite la cabecera (ICF `C0`, origen y destino intercambiados), el código de comando, un **código de fin** de 2 bytes (`0000` = correcto) y los datos.

- **FINS/UDP** envía la trama tal cual en un datagrama UDP al puerto 9600.
- **FINS/TCP** envuelve cada mensaje en una cabecera de 16 bytes: `"FINS"`, longitud (desde el campo comando), comando y código de error. Al conectar, el cliente envía su nodo (`FINS` `0000000C` `00000000` `00000000` `00000000` = "asígname un nodo") y el PLC responde con el nodo del cliente y el suyo. Después las tramas van con el comando `00000002`.

El código del protocolo está en [`app/src/main/java/io/github/xarosu/finsdroid/fins`](app/src/main/java/io/github/xarosu/finsdroid/fins) y no depende de Android:

| Archivo | Función |
|---------|---------|
| `FinsArea.kt` | Áreas de memoria y sus códigos de palabra y bit |
| `FinsAddress.kt` | Lectura y formato de `D100`, `W10.05`… |
| `FinsFrame.kt` | Construcción de comandos y validación de respuestas |
| `FinsTransport.kt` | Transportes FINS/TCP y FINS/UDP |
| `FinsClient.kt` | API de alto nivel: leer/escribir palabras y bits, info del PLC |
| `FinsErrors.kt` | Códigos de fin y errores FINS/TCP |
| `FinsSimulatorTransport.kt` | PLC en memoria |

## Compilar

Abre el proyecto en Android Studio (JDK 17) o:

```bash
./gradlew assembleDebug   # APK en app/build/outputs/apk/debug/
./gradlew test            # tests unitarios (protocolo, simulador, FINS/TCP por localhost)
```

## Estado

Versión 0.1.0. La capa de protocolo está cubierta por tests unitarios, incluido un servidor FINS/TCP falso en localhost. Aún no se ha probado con todas las familias de PLC: se agradecen informes y *pull requests*.

## Licencia

Copyright (C) 2026 X. Rodriguez

Este programa es software libre: puedes redistribuirlo y/o modificarlo bajo los términos de la **GNU General Public License** publicada por la Free Software Foundation, ya sea la **versión 3** de la Licencia o (a tu elección) cualquier versión posterior. Ver [LICENSE](LICENSE).
