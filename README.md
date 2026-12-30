# Bitácora 26

*Libro de guardia (log de contactos) gratuito para Windows: radioaficionados, Banda Ciudadana (CB 27 MHz) y radioclubs.*

**Nace como un libro de guardia para radioaficionados, Banda Ciudadana y radioclubs.**

Bitácora 26 es un programa gratuito para Windows que sirve para anotar los contactos (QSO) de la estación de forma sencilla y sin perder ninguno, sin tener que estar con varias aplicaciones y anotaciones: todo en un mismo sitio. Está pensado tanto para las bandas de radioaficionado como para la CB (27 MHz), y además para gestionar de manera sencilla algunos aspectos de un radioclub.

Es un proyecto personal que nace a raíz de mi inexperiencia y de la cantidad de aplicaciones interesantes que se pueden usar para nuestra afición, pero reuniéndolo todo en un mismo sitio.

![Ventana principal de Bitácora 26](capturas/principal.png)

*Ventana principal: banda de 20 m en USB, cascada del receptor RTL-SDR, mapa con la estación y el log de contactos.*

---

## ⬇️ Descarga

👉 **[Descargar la última versión](https://github.com/ea4ixr/Bitacora-26/releases/latest/download/Bitacora.26.zip)** (archivo `Bitacora.26.zip`, el programa completo)

También puedes ver todas las versiones y sus novedades en [Descargas](https://github.com/ea4ixr/Bitacora-26/releases).

🔄 **Se actualiza solo:** al abrirlo, el programa mira si hay una versión nueva y, si quieres, se actualiza sin perder nada. También puedes buscarla en *Acerca de → Información de la aplicación → Buscar actualizaciones*.


---

## ☕ Apoya el proyecto

<img src="capturas/logo-bitacora26.png" width="150" alt="Logo de Bitácora 26">

Bitácora 26 es gratuita y se comparte con todos los colegas. Si te ayuda en tu estación o en tu radioclub y quieres invitarme a un café, te lo agradeceré mucho: ayuda a pagar el servidor y las herramientas con las que se hace. ¡73 y buenos DX!

**[☕ Invitar a un café (PayPal)](https://www.paypal.com/donate/?hosted_button_id=GGPUFZFWW58JQ)**

Es un donativo voluntario, de una sola vez. No es una suscripción ni da derecho a nada a cambio.

---

## ✨ Qué puede hacer

### Libro de guardia
- Anota indicativo, nombre, QTH, locator, banda, modo, frecuencia y reportes RST.
- La hora se guarda siempre en **UTC**. Puedes elegir verla en UTC o en hora local.
- Busca los datos del corresponsal en **QRZ.com** con tu propia cuenta (para ver todos los datos, QRZ.com pide su suscripción *XML Logbook Data*, que es de pago). En CB nunca se consulta QRZ.com.
- Muestra la estación en un **mapa** (mapa de © colaboradores de OpenStreetMap), junto con la bandera del país.
- Permite **importar y exportar ficheros ADIF** (`.adi`) para pasarlos a otros programas: todo, por días o solo los contactos que marques.
- Permite **varios operadores** en el mismo ordenador, cada uno con su contraseña y su log.
- Permite **unificar tus logs** aunque utilices la aplicación en distintos ordenadores: no perderás ningún contacto.

### Cascada (waterfall)
- Muestra el espectro en cascada con un receptor **RTL-SDR**.
- También sin conectar la emisora: se ve la banda, se pincha en una señal y se oye. En *Mi Estación → RTL-SDR* se comprueba si está enchufado y si funciona.

### Satélites
- Todo en una ventana, con su botón: los pases, las imágenes y las fotos del tiempo.
- Qué satélites de radioaficionado pasan por encima de tu casa en las próximas 24 horas, hacia dónde apuntar la antena y en qué frecuencias hablar.
- Con una emisora de 2 m y 70 cm, los sigue: pone las dos frecuencias y las va corrigiendo durante el pase (en pruebas).
- También los que solo se escuchan: los que mandan imágenes, los del tiempo y las balizas en CW.
- Sin emisora, con un receptor **RTL-SDR**: se oyen por los altavoces y se ven las imágenes que mandan. Mientras tanto, la cascada enseña su señal (en pruebas).
- **Fotos del tiempo** de los satélites METEOR con el RTL-SDR: se van viendo según llegan, en color o en infrarrojo, y se guardan solas. Si se quiere, también los datos del satélite tal cual (CADU), para otros programas (en pruebas).

### Imágenes por radio (SSTV)
- Recibe las imágenes de la Estación Espacial, de los satélites y las que manda la gente en HF y en CB: se van viendo según llegan y se guardan solas.
- Vale cualquier sonido que entre en el ordenador: el de la emisora, o el del micrófono con un walkie al lado. También un RTL-SDR, sin emisora.

### Actividades y diplomas
- Puedes crear actividades **simples** (a un contacto) o **por puntos y bandas**.
- Tiene un **generador de diplomas en PDF** que crea los diplomas de los QSO de la actividad con un solo clic.

### Servicios en Internet
- Sube los contactos a **QRZ.com Logbook** (mediante la API de QRZ.com, que es de pago), **eQSL, Club Log, HRDLog y HamQTH**.
- Cada operador configura sus propias cuentas. Para usar cada servicio hace falta tener cuenta en él y aceptar sus condiciones.

### Radioclub
- Lleva la gestión de **socios, cuotas y actividades** del radioclub.
- Hay un **LOG del Radioclub compartido** entre los socios, a través de una carpeta en la nube (Google Drive o similar) o de un servidor FTP.
- Los datos y el **logo del radioclub** llegan solos a todos los socios.
- Cada socio se une con **su propia clave de invitación**, que solo vale con su indicativo. Al unirse, sus datos y los del radioclub se rellenan solos.
- Hay cuatro **papeles**: PC Radioclub (el ordenador maestro), Super Admin, Admin y Socio. El PC Radioclub decide qué puede hacer cada papel (**Gestionar permisos**).
- Cada socio aparece una sola vez, aunque tenga el programa en varios ordenadores; su papel va con él en todos.
- La lista de **Banda Ciudadana** se comparte entre los socios y se puede exportar e importar en `.adi`.
- **Seguridad:** todo va con contraseña. Cada usuario crea la suya, y solo él puede entrar con su usuario, anotar contactos y modificar los suyos.

---

## 🖼️ Capturas

**Banda Ciudadana:** los 40 canales a un clic, con el 9 y el 19 destacados.

![Vista de Banda Ciudadana](capturas/banda-ciudadana.png)

**Generador de diplomas:** colocas los datos sobre tu propia plantilla y se crean todos los diplomas de la actividad con un solo clic.

![Generador de diplomas](capturas/generador-diplomas.png)

**Diploma generado** (en PDF):

![Diploma de ejemplo](capturas/diploma-ejemplo.png)

**Radioclub: configuración.** Nombre, indicativos, logo y web del radioclub, y cómo se comparte con los socios (carpeta en la nube o FTP, clave de invitación y contraseña).

![Configurar Radioclub](capturas/configurar-radioclub.png)

**Radioclub: socios y papeles.** Cada socio sale una sola vez con sus ordenadores y su papel. Desde aquí se nombran los Super Admin y Admin, se saca la clave de invitación de cada socio y se puede expulsar a quien no deba estar.

![Socios del radioclub](capturas/socios-radioclub.png)

**Radioclub: gestionar permisos.** El PC Radioclub marca qué puede hacer cada papel.

![Gestionar permisos](capturas/gestionar-permisos.png)

**Primera vez con clave del radioclub.** El socio escribe su indicativo, pega su clave y sus datos se rellenan solos; al aceptar, ya está unido al radioclub.

![Primer arranque con clave del radioclub](capturas/primer-arranque-clave.png)

**Radioclub: gestión de socios y cuotas.** Altas, cuotas pagadas o pendientes por año y exportación de la lista.

![Gestión del radioclub](capturas/gestion-radioclub.png)

**LOG del Radioclub compartido.** Cada contacto indica qué operador lo hizo y con qué indicativo del radioclub; el botón *Sincronizar* envía lo nuevo y recoge lo de los demás socios.

![LOG del Radioclub](capturas/log-radioclub.png)

*Todos los indicativos, nombres y contactos de las capturas son inventados.*

---

## 💻 Requisitos

| Necesario | Para qué |
|---|---|
| Windows 10 u 11 de 64 bits | Siempre |
| [OmniRig](https://www.dxatlas.com/omnirig/) | Solo si tu emisora no se puede conectar con su propio cable ([mira la tuya](https://bitacora26.es/emisoras.html)) |
| Receptor RTL-SDR | Solo si quieres usar la cascada o recibir satélites sin emisora |
| [WSJT-X](https://wsjt.sourceforge.io/wsjtx.html) | Solo si lo prefieres: FT8 y FT4 ya van dentro |

---

## 🚀 Instalación

1. Descarga **[`Bitacora.26.zip`](https://github.com/ea4ixr/Bitacora-26/releases/latest/download/Bitacora.26.zip)** (la última versión).
2. Descomprímelo donde quieras, por ejemplo en el Escritorio.
3. Abre la carpeta **Bitacora 26** y haz doble clic en **`Bitacora 26.exe`**.
4. La primera vez te pedirá los datos del operador: indicativo, nombre, QTH y locator. Si tu radioclub te ha dado una clave de invitación, pulsa **Tengo clave del radioclub…**: se rellenan tus datos y te unes al radioclub sin más pasos.

Tus contactos y tu configuración se guardan en **Documentos\Libro de Guardia**. Si actualizas el programa a una versión nueva, no se pierde nada.

> **Windows puede mostrar un aviso** ("Windows protegió su PC") porque el programa no está firmado. Pulsa **"Más información" → "Ejecutar de todas formas"**.

---

## 📖 Primeros pasos

1. **Operador:** en *Configuración*, revisa tus datos de operador.
2. **Emisora:** en *Configuración → Configurar Emisoras*, añade tu emisora y el número de Rig que tiene en OmniRig. Después pulsa **Conectar CAT**.
3. **Anotar un contacto:** escribe el indicativo, completa los datos y guarda.
4. **Servicios en Internet:** en *Configuración → Configurar Servicios Online*, pon tus cuentas de QRZ, eQSL…
5. **Radioclub:** en *Configuración → Configurar Radioclub → Unirme con una clave…*, pega la clave de invitación que te ha dado tu radioclub (cada socio tiene la suya).

---

## ❓ Preguntas frecuentes

**¿Cuesta algo?**
No, es gratuito.

**¿Puedo usar WSJT-X y Bitácora 26 a la vez con la misma emisora?**
Sí. Enciéndelo en *Mi Estación → Compartir la emisora*: la ventana te dice qué poner en WSJT-X.

**¿Qué emisoras se pueden conectar?**
109 modelos de Yaesu, Kenwood, Icom, Elecraft, Xiegu y otras. En [Emisoras compatibles](https://bitacora26.es/emisoras.html) eliges la tuya y ves qué puedes hacer con ella.

**¿Dónde están mis datos?**
En **Documentos\Libro de Guardia**. Haz copia de esa carpeta de vez en cuando.

---

## ⚖️ Avisos legales y créditos

**Bitácora 26 no está afiliado, patrocinado ni respaldado** por ninguno de los programas o servicios que se nombran en esta página. Sus nombres y logotipos son marcas de sus respectivos propietarios, y aquí se mencionan solo para indicar con qué es compatible el programa.

**Programas y servicios externos** (cada uno tiene sus propias condiciones de uso):
- [QRZ.com](https://www.qrz.com) · [eQSL](https://www.eqsl.cc) · [Club Log](https://clublog.org) · [HRDLog](https://www.hrdlog.net) · [HamQTH](https://www.hamqth.com)
- [OmniRig](https://www.dxatlas.com/omnirig/), de Afreet Software (programa gratuito, se instala aparte).
- [WSJT-X](https://wsjt.sourceforge.io/wsjtx.html), de K1JT y colaboradores (licencia GPL v3). No hace falta: Bitácora 26 ya trae FT8, FT4 y WSPR, pero se puede usar a la vez.

**Datos y componentes incluidos:**
- Mapa: © colaboradores de [OpenStreetMap](https://www.openstreetmap.org/copyright), datos bajo licencia ODbL.
- Contornos del mapa del mundo: [Natural Earth](https://www.naturalearthdata.com) (dominio público).
- Satélites: órbitas y avisos de quién se oye, de [AMSAT](https://www.amsat.org); frecuencias y alguna órbita, de [SatNOGS DB](https://db.satnogs.org) (licencia [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/deed.es)).
- Banderas: [flag-icons](https://github.com/lipis/flag-icons), de Panayiotis Lipiridis (licencia MIT).
- Prefijos DXCC: derivados de [k0swe/dxcc-json](https://github.com/k0swe/dxcc-json) (licencia Apache 2.0), basado en la lista DXCC de la ARRL.
- [Apache PDFBox](https://pdfbox.apache.org) (Apache 2.0), [SQLite JDBC](https://github.com/xerial/sqlite-jdbc) (Apache 2.0) y [JACOB](https://github.com/freemansoft/jacob-project) (LGPL).
- [rtl-sdr / rtl_tcp](https://osmocom.org/projects/rtl-sdr/wiki) de Osmocom (licencia GPL 2.0).

- FT8, FT4 y WSPR: pasados a Java a partir de [WSJT-X](https://wsjt.sourceforge.io/) (K1JT y colaboradores, GPL v3) y [ft8_lib](https://github.com/kgoba/ft8_lib) (Kārlis Goba, MIT).
- RTTY: traducción a Java de la recepción de [MMTTY](https://github.com/n5ac/mmtty) (JE3HHT y Nobuyuki Oba, LGPL v3).
- SSTV: adaptación del descodificador de [Robot36](https://github.com/xdsopl/robot36) (Ahmet Inan, licencia 0BSD).
- Fotos del tiempo (METEOR): escrito siguiendo los pasos y las tablas de [meteor_decode y meteor_demod](https://github.com/dbdexter-dev) (dbdexter-dev, licencia MIT).

Los textos completos de todas las licencias van en la carpeta **licencias** del programa.

## 📜 Licencia y código fuente

Bitácora 26 es **software libre** con licencia **GNU GPL v3** ([LICENSE](LICENSE)), con los [términos adicionales](codigo/TERMINOS-ADICIONALES.txt) de conservación de la autoría.

El **código fuente completo** de cada versión está en la carpeta [**codigo**](codigo). Para compilarlo hacen falta JDK 25 y Maven; los pasos están en [codigo/LEEME.txt](codigo/LEEME.txt). Créditos de las piezas ajenas: [codigo/CREDITOS.txt](codigo/CREDITOS.txt).

**Privacidad:** los contactos que se ven en las capturas son **inventados**. Los datos que anotes en el programa se guardan en tu ordenador (y, si lo activas, en la carpeta o servidor que elijas para el radioclub). El programa solo se conecta a Internet para los servicios que tú configures, para tu cuenta de Bitácora 26 si la creas (confirmaciones, QSL, fichas y Cluster; ver la [política de privacidad](https://bitacora26.es/privacidad.html)), para buscar indicativos y para el mapa (OpenStreetMap, al que se envía el nombre del QTH que buscas).

El programa se ofrece **tal cual, sin garantías**. Úsalo bajo tu responsabilidad.

---

## 📬 Contacto

Javier Alguacil Gomar, **EA4IXR** · [info@bitacora26.es](mailto:info@bitacora26.es) · [bitacora26.es](https://bitacora26.es)

Para avisar de un fallo o proponer una mejora, usa la pestaña **[Issues](https://github.com/ea4ixr/Bitacora-26/issues)** de esta página.

73 y buenos DX.
