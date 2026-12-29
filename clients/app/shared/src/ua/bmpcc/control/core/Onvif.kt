// ONVIF: програма як IP-камера, яку PTZ-пульт знаходить своїм пошуком (SEARCH → ONVIF). 08.12.2026, побажання: «пульт не бачить
// програму для підключення». Керівництво Fomako KC608 Pro радить саме ONVIF («better compatibility»), а його екран показує
// лише H.264 — тому картинка йде нашим RTSP (помічник захоплення, rtsp.h), а ця служба віддає його адресу.
//
// Тут: оголошення в мережі (WS-Discovery, UDP 3702), мінімальні SOAP-служби Device / Media / PTZ / Imaging по HTTP і розбір
// їхніх запитів. Рухи, фокус, діафрагма, пресети стають тими самими [PtzCmd], що від VISCA й NDI, і виконує їх
// ui/PtzLink.kt. Пароль не перевіряється: пульт вимагає щось ввести — годиться будь-що (лише локальна мережа, вмикається
// вручну). Без мережі перевіряється через [handle] і [probeReply] (desktop/PtzSim.kt).
package ua.bmpcc.control.core

import java.io.BufferedInputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.Locale
import java.util.Timer
import java.util.TimerTask
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

/** Те, що службі треба знати від програми. Викликають потоки сокетів. */
interface OnvifHost {
    /** Сталий ідентифікатор «пристрою» (UUID без «urn:uuid:»). */
    val uuid: String
    val appVersion: String
    /** Адреса нашого потоку RTSP на цій адресі комп’ютера. */
    fun streamUrl(ip: String): String
    /** Номер пресета пульта, що відповідає першому банку голови (як у VISCA: 0 чи 1). */
    fun presetBase(): Int
    /** «Навпаки» панорама / нахил. */
    fun flipPan(): Boolean
    fun flipTilt(): Boolean
    /** Пульт щось запитав (для «пульт на зв’язку»). */
    fun alive(from: String)
    /** Рядок у журнал пульта; ask — пульт питає (повторює постійно), а не наказує. */
    fun log(from: String, text: String, ok: Boolean, ask: Boolean)
}

class OnvifServer(private val sink: PtzSink, private val host: OnvifHost) {
    @Volatile private var running = false
    private val socks = ArrayList<Closeable>()
    private val conns = ArrayList<Socket>()
    private val active = AtomicInteger()
    private var timer: Timer? = null
    private var moveStop: TimerTask? = null
    private var discovery: MulticastSocket? = null
    private val logged = HashMap<String, Long>()                    // щоб часті запити стану не забивали журнал
    private val group by lazy { InetSocketAddress(InetAddress.getByName(DISCOVERY_ADDR), DISCOVERY_PORT) }
    private val joined = HashSet<String>()                          // мережі, у яких слухаємо пошук камер
    private val instance = System.currentTimeMillis() / 1000
    private val msgNo = AtomicInteger()

    @Volatile var opened: List<String> = emptyList(); private set
    @Volatile var failed: List<String> = emptyList(); private set
    /** Порт HTTP, який оголошуємо пульту (перший відкритий). */
    @Volatile var httpPort = 0; private set

    @Synchronized fun start(ports: List<Int>, announce: Boolean) {
        if (running) return
        running = true
        timer = Timer("onvif-timer", true)
        val ok = ArrayList<String>(); val bad = ArrayList<String>()
        for (p in ports) try {
            val s = ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(p), 16) }
            socks += s; ok += "HTTP $p"
            if (httpPort == 0) httpPort = p
            thread("onvif-http-$p") { acceptLoop(s, p) }
        } catch (e: Exception) {
            // порт 80 на Android без прав системи не відкрити — це не помилка: пошук пульта працює через 8899
            if (!(p < 1024 && e.message?.contains("Permission denied", true) == true)) bad += "HTTP $p: ${e.message ?: e.javaClass.simpleName}"
        }
        searchable = announce && httpPort != 0
        if (searchable) { val why = openDiscovery(); if (why == null) ok += "UDP $DISCOVERY_PORT" else bad += "UDP $DISCOVERY_PORT: $why" }
        opened = ok; failed = bad
        if (httpPort == 0) stop()
    }

    private var searchable = false                                  // нас мають знаходити пошуком
    /** Слухати пошук камер; null — вийшло, інакше — чому ні. */
    private fun openDiscovery(): String? = try {
        Discovery.multicastHold(true)
        val m = MulticastSocket(null as java.net.SocketAddress?).apply { reuseAddress = true; bind(InetSocketAddress(DISCOVERY_PORT)) }
        joined.clear()
        for (ni in lanInterfaces()) runCatching { m.joinGroup(group, ni); joined += key(ni) }
        if (joined.isEmpty()) { m.close(); throw IOException(w("немає мережі", "no network", "нет сети")) }
        socks += m; discovery = m
        thread("onvif-discovery") { discoveryLoop(m) }
        thread("onvif-hello") { announceAll("Hello") }
        null
    } catch (e: Exception) { e.message ?: e.javaClass.simpleName }

    @Synchronized fun stop() {
        if (!running) { socks.forEach { runCatching { it.close() } }; socks.clear(); httpPort = 0; opened = emptyList(); return }
        running = false
        runCatching { announceAll("Bye") }
        Discovery.multicastHold(false)
        for (s in socks) runCatching { s.close() }
        for (c in conns) runCatching { c.close() }
        socks.clear(); conns.clear(); discovery = null
        timer?.cancel(); timer = null; moveStop = null
        httpPort = 0; opened = emptyList()
    }

    val isRunning: Boolean get() = running

    /** Мережа змінилася (кабель, Wi‑Fi, нова адреса) або з’явилася, коли програма вже працювала: слухати пошук камер і в
     *  новій — і одразу про себе сказати. */
    @Synchronized fun follow() {
        if (!running || !searchable) return
        val m = discovery ?: run {
            if (openDiscovery() == null) { val u = "UDP $DISCOVERY_PORT"; opened = opened + u; failed = failed.filterNot { it.startsWith(u) } }
            return
        }
        val now = lanInterfaces()
        val fresh = now.filter { key(it) !in joined }
        joined.retainAll(now.map { key(it) }.toSet())
        for (ni in fresh) { runCatching { m.joinGroup(group, ni) }; joined += key(ni) }         // «вже приєднано» — теж гаразд
        if (fresh.isNotEmpty()) thread("onvif-hello") { announceAll("Hello") }
    }
    private fun key(ni: NetworkInterface) = ni.name + " " + ni.inetAddresses.toList().filterIsInstance<Inet4Address>().joinToString { it.hostAddress }

    private fun thread(name: String, body: () -> Unit) = Thread(body, name).apply { isDaemon = true }.start()

    // ------------------------------------------------------------------------------------------------ HTTP
    private fun acceptLoop(ss: ServerSocket, port: Int) {
        while (running) {
            val c = try { ss.accept() } catch (e: IOException) { break }
            if (active.get() >= 12) { runCatching { c.close() }; continue }
            active.incrementAndGet()
            synchronized(this) { conns += c }
            thread("onvif-conn") { serve(c, port) }
        }
    }

    private fun readLine(i: InputStream): String? {
        val b = StringBuilder()
        while (true) {
            val c = i.read()
            if (c < 0) return if (b.isEmpty()) null else b.toString()
            if (c == '\n'.code) return b.toString().trimEnd('\r')
            b.append(c.toChar())
            if (b.length > 4096) return null
        }
    }
    private fun readN(i: InputStream, n: Int): ByteArray? {
        val b = ByteArray(n); var off = 0
        while (off < n) { val r = i.read(b, off, n - off); if (r < 0) return null; off += r }
        return b
    }

    private fun serve(c: Socket, port: Int) {
        try {
            c.soTimeout = 15000
            val from = (c.remoteSocketAddress as? InetSocketAddress)?.address?.hostAddress ?: "?"
            val inp = BufferedInputStream(c.getInputStream()); val out = c.getOutputStream()
            while (running) {
                val first = readLine(inp) ?: break
                if (first.isEmpty()) continue
                val head = HashMap<String, String>()
                while (true) { val l = readLine(inp) ?: return; if (l.isEmpty()) break; head[l.substringBefore(':').trim().lowercase(Locale.ROOT)] = l.substringAfter(':', "").trim() }
                val parts = first.split(' ')
                val method = parts.getOrElse(0) { "" }; val path = parts.getOrElse(1) { "/" }
                if (head["expect"]?.startsWith("100") == true) { out.write("HTTP/1.1 100 Continue\r\n\r\n".toByteArray()); out.flush() }
                val body: ByteArray = if (head["transfer-encoding"]?.contains("chunked", true) == true) {
                    val acc = java.io.ByteArrayOutputStream()
                    while (true) {
                        val n = (readLine(inp) ?: return).substringBefore(';').trim().toInt(16)
                        if (n == 0) { readLine(inp); break }
                        if (n < 0 || acc.size() + n > MAX_BODY) return
                        acc.write(readN(inp, n) ?: return); readLine(inp)
                    }
                    acc.toByteArray()
                } else {
                    val n = head["content-length"]?.toIntOrNull() ?: 0
                    if (n < 0 || n > MAX_BODY) return
                    readN(inp, n) ?: return
                }
                val (code, xml) = if (method == "POST") {
                    val ip = c.localAddress.hostAddress.substringBefore('%')
                    handle(path, String(body, Charsets.UTF_8), from, ip, port)
                } else 405 to ""
                val bytes = xml.toByteArray(Charsets.UTF_8)
                val reason = when (code) { 200 -> "OK"; 400 -> "Bad Request"; 405 -> "Method Not Allowed"; else -> "Internal Server Error" }
                val soap11 = xml.contains("http://schemas.xmlsoap.org/soap/envelope/")
                val keep = head["connection"]?.equals("keep-alive", true) == true
                out.write(("HTTP/1.1 $code $reason\r\nServer: BMPCC-Control\r\nContent-Type: ${if (soap11) "text/xml" else "application/soap+xml"}; charset=utf-8\r\n" +
                    "Content-Length: ${bytes.size}\r\nConnection: ${if (keep) "keep-alive" else "close"}\r\n\r\n").toByteArray())
                out.write(bytes); out.flush()
                if (!keep) break
            }
        } catch (e: Exception) {
        } finally {
            runCatching { c.close() }
            synchronized(this) { conns.remove(c) }
            active.decrementAndGet()
        }
    }

    // ------------------------------------------------------------------------------------------------ SOAP
    /** Запит SOAP → (код HTTP, відповідь). */
    fun handle(path: String, request: String, from: String, ip: String, port: Int): Pair<Int, String> {
        val doc = MiniXml.parse(request) ?: return fault(false, "ter:InvalidArgVal", "bad XML", sender = true)
        val soap11 = doc.ns == "http://schemas.xmlsoap.org/soap/envelope/"
        val op = doc.child("Body")?.children?.firstOrNull() ?: return fault(soap11, "ter:InvalidArgVal", "no body", sender = true)
        val svc = when {
            op.ns.endsWith("/device/wsdl") -> "device"
            op.ns.endsWith("/media/wsdl") -> "media"
            op.ns.endsWith("/ptz/wsdl") -> "ptz"
            op.ns.endsWith("/imaging/wsdl") -> "imaging"
            path.contains("media") -> "media"
            path.contains("ptz") -> "ptz"
            path.contains("imaging") -> "imaging"
            else -> "device"
        }
        host.alive(from)
        val base = "http://$ip:$port/onvif"
        val result: String? = try {
            when (svc) {
                "device" -> device(op, base, ip, port)
                "media" -> media(op, ip)
                "ptz" -> ptz(op, from)
                else -> imaging(op, from)
            }
        } catch (e: Refused) {
            return fault(soap11, "ter:Action", e.message ?: "refused", sender = false)
        } catch (e: Exception) {
            return fault(soap11, "ter:InvalidArgVal", e.javaClass.simpleName, sender = true)
        }
        if (op.name !in MOVES) once(from, "ONVIF ${op.name}" + if (result == null) w(" → не підтримується", " → not supported", " → не поддерживается") else "", result != null)
        return if (result == null) fault(soap11, "ter:ActionNotSupported", "${op.name} is not supported", sender = false)
        else 200 to envelope(soap11, result)
    }

    private class Refused(message: String) : Exception(message)

    private fun once(from: String, text: String, ok: Boolean, every: Long = 30_000) {
        val now = System.currentTimeMillis()
        val key = "$from $text"
        synchronized(logged) { if (now - (logged[key] ?: 0L) < every) return; if (logged.size > 500) logged.clear(); logged[key] = now }
        host.log(from, text, ok, true)
    }

    /** Віддати команду виконавцеві; у журнал — команда й чому не виконано (якщо ні). */
    private fun run(cmd: PtzCmd, from: String): String? {
        val why = sink.apply(cmd)
        host.log(from, cmd.text() + (why?.let { " → $it" } ?: ""), why == null, false)
        return why
    }

    private fun device(op: XmlNode, base: String, ip: String, port: Int): String? = when (op.name) {
        "GetSystemDateAndTime" -> {
            val c = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"))
            val t = "<tt:Time><tt:Hour>${c.get(java.util.Calendar.HOUR_OF_DAY)}</tt:Hour><tt:Minute>${c.get(java.util.Calendar.MINUTE)}</tt:Minute><tt:Second>${c.get(java.util.Calendar.SECOND)}</tt:Second></tt:Time>" +
                "<tt:Date><tt:Year>${c.get(java.util.Calendar.YEAR)}</tt:Year><tt:Month>${c.get(java.util.Calendar.MONTH) + 1}</tt:Month><tt:Day>${c.get(java.util.Calendar.DAY_OF_MONTH)}</tt:Day></tt:Date>"
            "<tds:GetSystemDateAndTimeResponse><tds:SystemDateAndTime><tt:DateTimeType>NTP</tt:DateTimeType><tt:DaylightSavings>false</tt:DaylightSavings>" +
                "<tt:TimeZone><tt:TZ>UTC0</tt:TZ></tt:TimeZone><tt:UTCDateTime>$t</tt:UTCDateTime><tt:LocalDateTime>$t</tt:LocalDateTime></tds:SystemDateAndTime></tds:GetSystemDateAndTimeResponse>"
        }
        "SetSystemDateAndTime" -> "<tds:SetSystemDateAndTimeResponse/>"
        "GetDeviceInformation" -> "<tds:GetDeviceInformationResponse><tds:Manufacturer>BMPCC Control</tds:Manufacturer><tds:Model>BMPCC4K-PTZ</tds:Model>" +
            "<tds:FirmwareVersion>${x(host.appVersion)}</tds:FirmwareVersion><tds:SerialNumber>${x(host.uuid.takeLast(12))}</tds:SerialNumber><tds:HardwareId>bmpcc-control</tds:HardwareId></tds:GetDeviceInformationResponse>"
        "GetCapabilities" -> "<tds:GetCapabilitiesResponse><tds:Capabilities>" +
            "<tt:Device><tt:XAddr>$base/device_service</tt:XAddr><tt:Network><tt:IPFilter>false</tt:IPFilter><tt:ZeroConfiguration>false</tt:ZeroConfiguration><tt:IPVersion6>false</tt:IPVersion6><tt:DynDNS>false</tt:DynDNS></tt:Network>" +
            "<tt:System><tt:DiscoveryResolve>false</tt:DiscoveryResolve><tt:DiscoveryBye>true</tt:DiscoveryBye><tt:RemoteDiscovery>false</tt:RemoteDiscovery><tt:SystemBackup>false</tt:SystemBackup><tt:SystemLogging>false</tt:SystemLogging><tt:FirmwareUpgrade>false</tt:FirmwareUpgrade>" +
            "<tt:SupportedVersions><tt:Major>2</tt:Major><tt:Minor>5</tt:Minor></tt:SupportedVersions></tt:System><tt:IO><tt:InputConnectors>0</tt:InputConnectors><tt:RelayOutputs>0</tt:RelayOutputs></tt:IO></tt:Device>" +
            "<tt:Imaging><tt:XAddr>$base/imaging_service</tt:XAddr></tt:Imaging>" +
            "<tt:Media><tt:XAddr>$base/media_service</tt:XAddr><tt:StreamingCapabilities><tt:RTPMulticast>false</tt:RTPMulticast><tt:RTP_TCP>true</tt:RTP_TCP><tt:RTP_RTSP_TCP>true</tt:RTP_RTSP_TCP></tt:StreamingCapabilities></tt:Media>" +
            "<tt:PTZ><tt:XAddr>$base/ptz_service</tt:XAddr></tt:PTZ></tds:Capabilities></tds:GetCapabilitiesResponse>"
        "GetServices" -> "<tds:GetServicesResponse>" + listOf("http://www.onvif.org/ver10/device/wsdl" to "device_service", "http://www.onvif.org/ver10/media/wsdl" to "media_service",
            "http://www.onvif.org/ver20/ptz/wsdl" to "ptz_service", "http://www.onvif.org/ver20/imaging/wsdl" to "imaging_service").joinToString("") { (ns, p) ->
            "<tds:Service><tds:Namespace>$ns</tds:Namespace><tds:XAddr>$base/$p</tds:XAddr><tds:Version><tt:Major>2</tt:Major><tt:Minor>5</tt:Minor></tds:Version></tds:Service>" } + "</tds:GetServicesResponse>"
        "GetServiceCapabilities" -> "<tds:GetServiceCapabilitiesResponse><tds:Capabilities><tds:Network/><tds:Security/><tds:System/></tds:Capabilities></tds:GetServiceCapabilitiesResponse>"
        "GetScopes" -> "<tds:GetScopesResponse>" + scopes().joinToString("") { "<tds:Scopes><tt:ScopeDef>Fixed</tt:ScopeDef><tt:ScopeItem>$it</tt:ScopeItem></tds:Scopes>" } + "</tds:GetScopesResponse>"
        "GetNetworkInterfaces" -> "<tds:GetNetworkInterfacesResponse><tds:NetworkInterfaces token=\"eth0\"><tt:Enabled>true</tt:Enabled><tt:Info><tt:Name>eth0</tt:Name><tt:HwAddress>${mac(ip)}</tt:HwAddress><tt:MTU>1500</tt:MTU></tt:Info>" +
            "<tt:IPv4><tt:Enabled>true</tt:Enabled><tt:Config><tt:Manual><tt:Address>$ip</tt:Address><tt:PrefixLength>24</tt:PrefixLength></tt:Manual><tt:DHCP>true</tt:DHCP></tt:Config></tt:IPv4></tds:NetworkInterfaces></tds:GetNetworkInterfacesResponse>"
        "GetNetworkProtocols" -> "<tds:GetNetworkProtocolsResponse><tds:NetworkProtocols><tt:Name>HTTP</tt:Name><tt:Enabled>true</tt:Enabled><tt:Port>$port</tt:Port></tds:NetworkProtocols>" +
            "<tds:NetworkProtocols><tt:Name>RTSP</tt:Name><tt:Enabled>true</tt:Enabled><tt:Port>${host.streamUrl(ip).substringAfterLast(':').substringBefore('/')}</tt:Port></tds:NetworkProtocols></tds:GetNetworkProtocolsResponse>"
        "GetHostname" -> "<tds:GetHostnameResponse><tds:HostnameInformation><tt:FromDHCP>false</tt:FromDHCP><tt:Name>BMPCC-Control</tt:Name></tds:HostnameInformation></tds:GetHostnameResponse>"
        "GetUsers" -> "<tds:GetUsersResponse/>"
        "GetDNS" -> "<tds:GetDNSResponse><tds:DNSInformation><tt:FromDHCP>true</tt:FromDHCP></tds:DNSInformation></tds:GetDNSResponse>"
        "GetNTP" -> "<tds:GetNTPResponse><tds:NTPInformation><tt:FromDHCP>true</tt:FromDHCP></tds:NTPInformation></tds:GetNTPResponse>"
        else -> null
    }

    // Два профілі з одним потоком: пульт має перемикач HD/SD і може брати будь-який
    private fun videoSourceConfig(tag: String) = "<$tag token=\"vsc\"><tt:Name>vsc</tt:Name><tt:UseCount>2</tt:UseCount><tt:SourceToken>vs0</tt:SourceToken><tt:Bounds x=\"0\" y=\"0\" width=\"1280\" height=\"720\"/></$tag>"
    private fun videoEncoderConfig(tag: String, token: String) = "<$tag token=\"$token\"><tt:Name>$token</tt:Name><tt:UseCount>1</tt:UseCount><tt:Encoding>H264</tt:Encoding><tt:Resolution><tt:Width>1280</tt:Width><tt:Height>720</tt:Height></tt:Resolution>" +
        "<tt:Quality>5</tt:Quality><tt:RateControl><tt:FrameRateLimit>30</tt:FrameRateLimit><tt:EncodingInterval>1</tt:EncodingInterval><tt:BitrateLimit>3000</tt:BitrateLimit></tt:RateControl><tt:H264><tt:GovLength>60</tt:GovLength><tt:H264Profile>Main</tt:H264Profile></tt:H264>" +
        "<tt:Multicast><tt:Address><tt:Type>IPv4</tt:Type><tt:IPv4Address>0.0.0.0</tt:IPv4Address></tt:Address><tt:Port>0</tt:Port><tt:TTL>1</tt:TTL><tt:AutoStart>false</tt:AutoStart></tt:Multicast><tt:SessionTimeout>PT60S</tt:SessionTimeout></$tag>"
    private fun profile(tag: String, token: String) = "<$tag token=\"$token\" fixed=\"true\"><tt:Name>$token</tt:Name>" + videoSourceConfig("tt:VideoSourceConfiguration") +
        videoEncoderConfig("tt:VideoEncoderConfiguration", "vec_$token") + ptzConfig("tt:PTZConfiguration") + "</$tag>"

    private fun media(op: XmlNode, ip: String): String? = when (op.name) {
        "GetProfiles" -> "<trt:GetProfilesResponse>" + profile("trt:Profiles", "main") + profile("trt:Profiles", "sub") + "</trt:GetProfilesResponse>"
        "GetProfile" -> "<trt:GetProfileResponse>" + profile("trt:Profile", if (op.child("ProfileToken")?.text == "sub") "sub" else "main") + "</trt:GetProfileResponse>"
        "GetStreamUri" -> "<trt:GetStreamUriResponse><trt:MediaUri><tt:Uri>${x(host.streamUrl(ip))}</tt:Uri><tt:InvalidAfterConnect>false</tt:InvalidAfterConnect><tt:InvalidAfterReboot>false</tt:InvalidAfterReboot><tt:Timeout>PT60S</tt:Timeout></trt:MediaUri></trt:GetStreamUriResponse>"
        "GetVideoSources" -> "<trt:GetVideoSourcesResponse><trt:VideoSources token=\"vs0\"><tt:Framerate>30</tt:Framerate><tt:Resolution><tt:Width>1280</tt:Width><tt:Height>720</tt:Height></tt:Resolution></trt:VideoSources></trt:GetVideoSourcesResponse>"
        "GetVideoSourceConfigurations" -> "<trt:GetVideoSourceConfigurationsResponse>" + videoSourceConfig("trt:Configurations") + "</trt:GetVideoSourceConfigurationsResponse>"
        "GetVideoSourceConfiguration" -> "<trt:GetVideoSourceConfigurationResponse>" + videoSourceConfig("trt:Configuration") + "</trt:GetVideoSourceConfigurationResponse>"
        "GetVideoEncoderConfigurations" -> "<trt:GetVideoEncoderConfigurationsResponse>" + videoEncoderConfig("trt:Configurations", "vec_main") + videoEncoderConfig("trt:Configurations", "vec_sub") + "</trt:GetVideoEncoderConfigurationsResponse>"
        "GetVideoEncoderConfiguration" -> "<trt:GetVideoEncoderConfigurationResponse>" + videoEncoderConfig("trt:Configuration", op.child("ConfigurationToken")?.text?.takeIf { it == "vec_sub" } ?: "vec_main") + "</trt:GetVideoEncoderConfigurationResponse>"
        "GetVideoEncoderConfigurationOptions" -> "<trt:GetVideoEncoderConfigurationOptionsResponse><trt:Options><tt:QualityRange><tt:Min>1</tt:Min><tt:Max>10</tt:Max></tt:QualityRange><tt:H264><tt:ResolutionsAvailable><tt:Width>1280</tt:Width><tt:Height>720</tt:Height></tt:ResolutionsAvailable>" +
            "<tt:GovLengthRange><tt:Min>1</tt:Min><tt:Max>60</tt:Max></tt:GovLengthRange><tt:FrameRateRange><tt:Min>1</tt:Min><tt:Max>30</tt:Max></tt:FrameRateRange><tt:EncodingIntervalRange><tt:Min>1</tt:Min><tt:Max>1</tt:Max></tt:EncodingIntervalRange><tt:H264ProfilesSupported>Main</tt:H264ProfilesSupported></tt:H264></trt:Options></trt:GetVideoEncoderConfigurationOptionsResponse>"
        "SetVideoEncoderConfiguration" -> "<trt:SetVideoEncoderConfigurationResponse/>"
        "GetAudioSources" -> "<trt:GetAudioSourcesResponse/>"
        "GetAudioEncoderConfigurations" -> "<trt:GetAudioEncoderConfigurationsResponse/>"
        "GetServiceCapabilities" -> "<trt:GetServiceCapabilitiesResponse><trt:Capabilities><trt:ProfileCapabilities MaximumNumberOfProfiles=\"2\"/><trt:StreamingCapabilities RTPMulticast=\"false\" RTP_TCP=\"true\" RTP_RTSP_TCP=\"true\"/></trt:Capabilities></trt:GetServiceCapabilitiesResponse>"
        else -> null
    }

    private val pos = "http://www.onvif.org/ver10/tptz/PanTiltSpaces/PositionGenericSpace"
    private val zpos = "http://www.onvif.org/ver10/tptz/ZoomSpaces/PositionGenericSpace"
    private val zrel = "http://www.onvif.org/ver10/tptz/ZoomSpaces/TranslationGenericSpace"
    private val vel = "http://www.onvif.org/ver10/tptz/PanTiltSpaces/VelocityGenericSpace"
    private val zvel = "http://www.onvif.org/ver10/tptz/ZoomSpaces/VelocityGenericSpace"
    private val spd = "http://www.onvif.org/ver10/tptz/PanTiltSpaces/GenericSpeedSpace"
    private val zspd = "http://www.onvif.org/ver10/tptz/ZoomSpaces/ZoomGenericSpeedSpace"
    /** Зум «у положення» й «на стільки» оголошуємо, лише коли він справді вміє (блок FZ-1 із межами або моторний об’єктив). */
    private fun zoomSpaces() = if (!sink.info().zoomTo) "" else "<tt:AbsoluteZoomPositionSpace>${range(zpos, 0, 1, false)}</tt:AbsoluteZoomPositionSpace>" +
        "<tt:RelativeZoomTranslationSpace>${range(zrel, -1, 1, false)}</tt:RelativeZoomTranslationSpace>"
    private fun range(uri: String, lo: Int, hi: Int, y: Boolean) = "<tt:URI>$uri</tt:URI><tt:XRange><tt:Min>$lo</tt:Min><tt:Max>$hi</tt:Max></tt:XRange>" +
        if (y) "<tt:YRange><tt:Min>$lo</tt:Min><tt:Max>$hi</tt:Max></tt:YRange>" else ""
    // «PantTilt» — помилка в самій схемі ONVIF, саме такою назвою її й чекають
    private fun ptzConfig(tag: String) = "<$tag token=\"ptzc\"><tt:Name>ptzc</tt:Name><tt:UseCount>2</tt:UseCount><tt:NodeToken>ptznode</tt:NodeToken>" +
        "<tt:DefaultAbsolutePantTiltPositionSpace>$pos</tt:DefaultAbsolutePantTiltPositionSpace><tt:DefaultAbsoluteZoomPositionSpace>$zpos</tt:DefaultAbsoluteZoomPositionSpace>" +
        "<tt:DefaultContinuousPanTiltVelocitySpace>$vel</tt:DefaultContinuousPanTiltVelocitySpace><tt:DefaultContinuousZoomVelocitySpace>$zvel</tt:DefaultContinuousZoomVelocitySpace>" +
        "<tt:DefaultPTZSpeed><tt:PanTilt x=\"0.5\" y=\"0.5\" space=\"$spd\"/><tt:Zoom x=\"0.5\" space=\"$zspd\"/></tt:DefaultPTZSpeed><tt:DefaultPTZTimeout>PT10S</tt:DefaultPTZTimeout>" +
        "<tt:PanTiltLimits><tt:Range>${range(pos, -1, 1, true)}</tt:Range></tt:PanTiltLimits><tt:ZoomLimits><tt:Range>${range(zpos, 0, 1, false)}</tt:Range></tt:ZoomLimits></$tag>"

    private fun presetNumber(op: XmlNode): Int? = op.child("PresetToken")?.text?.toIntOrNull() ?: op.child("PresetName")?.text?.filter { it.isDigit() }?.toIntOrNull()

    private fun ptz(op: XmlNode, from: String): String? = when (op.name) {
        "GetNodes", "GetNode" -> {
            val tag = if (op.name == "GetNode") "tptz:PTZNode" else "tptz:PTZNode"
            "<tptz:${op.name}Response><$tag token=\"ptznode\" FixedHomePosition=\"false\"><tt:Name>ptznode</tt:Name><tt:SupportedPTZSpaces>" +
                "<tt:ContinuousPanTiltVelocitySpace>${range(vel, -1, 1, true)}</tt:ContinuousPanTiltVelocitySpace><tt:ContinuousZoomVelocitySpace>${range(zvel, -1, 1, false)}</tt:ContinuousZoomVelocitySpace>" +
                "${zoomSpaces()}<tt:PanTiltSpeedSpace>${range(spd, 0, 1, false)}</tt:PanTiltSpeedSpace><tt:ZoomSpeedSpace>${range(zspd, 0, 1, false)}</tt:ZoomSpeedSpace></tt:SupportedPTZSpaces>" +
                "<tt:MaximumNumberOfPresets>$PRESETS</tt:MaximumNumberOfPresets><tt:HomeSupported>false</tt:HomeSupported></$tag></tptz:${op.name}Response>"
        }
        "GetConfigurations" -> "<tptz:GetConfigurationsResponse>" + ptzConfig("tptz:PTZConfiguration") + "</tptz:GetConfigurationsResponse>"
        "GetConfiguration" -> "<tptz:GetConfigurationResponse>" + ptzConfig("tptz:PTZConfiguration") + "</tptz:GetConfigurationResponse>"
        "GetConfigurationOptions" -> "<tptz:GetConfigurationOptionsResponse><tptz:PTZConfigurationOptions><tt:Spaces><tt:ContinuousPanTiltVelocitySpace>${range(vel, -1, 1, true)}</tt:ContinuousPanTiltVelocitySpace>" +
            "<tt:ContinuousZoomVelocitySpace>${range(zvel, -1, 1, false)}</tt:ContinuousZoomVelocitySpace>${zoomSpaces()}</tt:Spaces><tt:PTZTimeout><tt:Min>PT1S</tt:Min><tt:Max>PT60S</tt:Max></tt:PTZTimeout></tptz:PTZConfigurationOptions></tptz:GetConfigurationOptionsResponse>"
        "GetCompatibleConfigurations" -> "<tptz:GetCompatibleConfigurationsResponse>" + ptzConfig("tptz:PTZConfiguration") + "</tptz:GetCompatibleConfigurationsResponse>"
        "GetServiceCapabilities" -> "<tptz:GetServiceCapabilitiesResponse><tptz:Capabilities EFlip=\"false\" Reverse=\"false\"/></tptz:GetServiceCapabilitiesResponse>"
        "ContinuousMove" -> {
            val v = op.child("Velocity")
            val pt = v?.child("PanTilt"); val z = v?.child("Zoom")
            if (pt != null) {
                var px = pt.num("x"); var py = pt.num("y")
                if (host.flipPan()) px = -px
                if (host.flipTilt()) py = -py
                run(PtzCmd.Drive(px, py), from)
            }
            if (z != null) run(PtzCmd.Zoom(z.num("x")), from)
            // пульт може не слати «стоп», а покладатися на Timeout — виконуємо й це
            arm(op.child("Timeout")?.text?.let(::seconds), from)
            "<tptz:ContinuousMoveResponse/>"
        }
        "Stop" -> {
            disarm()
            val pt = op.child("PanTilt")?.text; val z = op.child("Zoom")?.text
            val none = pt == null && z == null
            if (none || pt.equals("true", true) || pt == "1") run(PtzCmd.Drive(0f, 0f), from)
            if (none || z.equals("true", true) || z == "1") run(PtzCmd.Zoom(0f), from)
            "<tptz:StopResponse/>"
        }
        "GetStatus" -> {
            val i = sink.info()
            "<tptz:GetStatusResponse><tptz:PTZStatus><tt:Position><tt:PanTilt x=\"${f(i.panDeg / 180f)}\" y=\"${f(i.tiltDeg / 90f)}\" space=\"$pos\"/><tt:Zoom x=\"${f(i.zoom)}\" space=\"$zpos\"/></tt:Position>" +
                "<tt:MoveStatus><tt:PanTilt>${going(i.headMoving)}</tt:PanTilt><tt:Zoom>${going(i.zoomMoving)}</tt:Zoom></tt:MoveStatus><tt:UtcTime>${utc()}</tt:UtcTime></tptz:PTZStatus></tptz:GetStatusResponse>"
        }
        "GetPresets" -> {
            val b = host.presetBase()
            "<tptz:GetPresetsResponse>" + (0 until PRESETS).joinToString("") { "<tptz:Preset token=\"${b + it}\"><tt:Name>${b + it}</tt:Name></tptz:Preset>" } + "</tptz:GetPresetsResponse>"
        }
        "GotoPreset" -> {
            val n = presetNumber(op) ?: throw Refused("no preset")
            disarm()                                     // «стоп» за Timeout минулого руху обірвав би пресет
            run(PtzCmd.PresetRecall(n), from)?.let { throw Refused(it) }
            "<tptz:GotoPresetResponse/>"
        }
        "SetPreset" -> {
            val n = presetNumber(op) ?: throw Refused("preset number is missing")
            run(PtzCmd.PresetSet(n), from)?.let { throw Refused(it) }
            "<tptz:SetPresetResponse><tptz:PresetToken>$n</tptz:PresetToken></tptz:SetPresetResponse>"
        }
        "RemovePreset" -> {
            val n = presetNumber(op) ?: throw Refused("no preset")
            run(PtzCmd.PresetReset(n), from)?.let { throw Refused(it) }
            "<tptz:RemovePresetResponse/>"
        }
        "SendAuxiliaryCommand" -> "<tptz:SendAuxiliaryCommandResponse/>"
        // зум у положення вміємо (блок FZ-1 або моторний об’єктив), голову — ні: вона свого положення не повідомляє
        "AbsoluteMove", "RelativeMove", "GotoHomePosition", "SetHomePosition" -> if (zoomTo(op, from)) "<tptz:${op.name}Response/>" else {
            host.log(from, "ONVIF ${op.name} → " + w("не виконується: голова не повідомляє свого положення", "not done: the head does not report its position", "не выполняется: голова не сообщает своё положение"), false, false)
            null
        }
        else -> null
    }

    private fun going(on: Boolean) = if (on) "MOVING" else "IDLE"
    /** Зум із AbsoluteMove / RelativeMove; false — у команді його немає або зум «у положення» зараз не можна. */
    private fun zoomTo(op: XmlNode, from: String): Boolean {
        val rel = op.name == "RelativeMove"
        val z = (if (rel) op.child("Translation") else if (op.name == "AbsoluteMove") op.child("Position") else null)?.child("Zoom") ?: return false
        val i = sink.info(); if (!i.zoomTo || rel && !i.zoomKnown) return false
        run(PtzCmd.ZoomTo(((if (rel) i.zoom else 0f) + z.num("x")).coerceIn(0f, 1f)), from)
        return true
    }
    // Те, що ми віддали пульту (справжні діафрагма й підсилення камери), — щоб «прочитав і записав назад» нічого не міняло
    @Volatile private var irisShown = 0.5f; @Volatile private var gainShown = 0.5f
    private fun imaging(op: XmlNode, from: String): String? = when (op.name) {
        "GetImagingSettings" -> sink.info().let { irisShown = it.irisPart; gainShown = it.gainPart; "<timg:GetImagingSettingsResponse><timg:ImagingSettings><tt:Exposure><tt:Mode>MANUAL</tt:Mode><tt:Gain>${f(gainShown)}</tt:Gain><tt:Iris>${f(irisShown)}</tt:Iris></tt:Exposure>" +
            "<tt:Focus><tt:AutoFocusMode>MANUAL</tt:AutoFocusMode></tt:Focus><tt:WhiteBalance><tt:Mode>MANUAL</tt:Mode></tt:WhiteBalance></timg:ImagingSettings></timg:GetImagingSettingsResponse>" }
        "GetOptions" -> "<timg:GetOptionsResponse><timg:ImagingOptions><tt:Exposure><tt:Mode>AUTO</tt:Mode><tt:Mode>MANUAL</tt:Mode><tt:Gain><tt:Min>0</tt:Min><tt:Max>1</tt:Max></tt:Gain><tt:Iris><tt:Min>0</tt:Min><tt:Max>1</tt:Max></tt:Iris></tt:Exposure>" +
            "<tt:Focus><tt:AutoFocusModes>AUTO</tt:AutoFocusModes><tt:AutoFocusModes>MANUAL</tt:AutoFocusModes></tt:Focus><tt:WhiteBalance><tt:Mode>AUTO</tt:Mode><tt:Mode>MANUAL</tt:Mode></tt:WhiteBalance></timg:ImagingOptions></timg:GetOptionsResponse>"
        "GetMoveOptions" -> "<timg:GetMoveOptionsResponse><timg:MoveOptions><tt:Absolute><tt:Position><tt:Min>0</tt:Min><tt:Max>1</tt:Max></tt:Position></tt:Absolute><tt:Relative><tt:Distance><tt:Min>-1</tt:Min><tt:Max>1</tt:Max></tt:Distance></tt:Relative><tt:Continuous><tt:Speed><tt:Min>-1</tt:Min><tt:Max>1</tt:Max></tt:Speed></tt:Continuous></timg:MoveOptions></timg:GetMoveOptionsResponse>"
        "Move" -> {
            val fx = op.child("Focus")
            val c = fx?.child("Continuous"); val a = fx?.child("Absolute"); val r = fx?.child("Relative")
            when {
                c != null -> run(PtzCmd.Focus((c.child("Speed")?.text?.toFloatOrNull() ?: 0f).coerceIn(-1f, 1f)), from)
                a != null -> run(PtzCmd.FocusTo((a.child("Position")?.text?.toFloatOrNull() ?: 0f).coerceIn(0f, 1f)), from)
                r != null -> sink.info().let { i ->                              // «на стільки від поточного» — лише якщо положення відоме
                    val d = r.child("Distance")?.text?.toFloatOrNull() ?: 0f
                    run(if (i.focusKnown) PtzCmd.FocusTo((i.focus + d).coerceIn(0f, 1f)) else PtzCmd.Unsupported(w("фокус на відстань від поточного", "relative focus", "фокус относительно текущего")), from)
                }
            }
            "<timg:MoveResponse/>"
        }
        "Stop" -> { run(PtzCmd.Focus(0f), from); "<timg:StopResponse/>" }
        "GetStatus" -> sink.info().let { "<timg:GetStatusResponse><timg:Status><tt:FocusStatus20><tt:Position>${f(it.focus)}</tt:Position><tt:MoveStatus>${going(it.focusMoving)}</tt:MoveStatus></tt:FocusStatus20></timg:Status></timg:GetStatusResponse>" }
        "SetImagingSettings" -> {
            val s = op.child("ImagingSettings")
            val e = s?.child("Exposure")
            if (e?.child("Mode")?.text == "AUTO") run(PtzCmd.IrisAuto, from)
            else if (e != null) {
                fun changed(n: String, shown: Float) = e.child(n)?.text?.toFloatOrNull()?.coerceIn(0f, 1f)?.takeIf { kotlin.math.abs(it - shown) > 0.005f }
                val iris = changed("Iris", irisShown); val gain = changed("Gain", gainShown)
                iris?.let { irisShown = it }; gain?.let { gainShown = it }
                if (iris != null || gain != null) run(PtzCmd.ExposureTo(iris, gain, null), from)
            }
            if (s?.child("Focus")?.child("AutoFocusMode")?.text == "AUTO") run(PtzCmd.FocusOnePush, from)
            if (s?.child("WhiteBalance")?.child("Mode")?.text == "AUTO") run(PtzCmd.WbOnePush, from)
            "<timg:SetImagingSettingsResponse/>"
        }
        "GetServiceCapabilities" -> "<timg:GetServiceCapabilitiesResponse><timg:Capabilities ImageStabilization=\"false\"/></timg:GetServiceCapabilitiesResponse>"
        else -> null
    }

    @Synchronized private fun arm(sec: Double?, from: String) {
        moveStop?.cancel(); moveStop = null
        if (sec == null || sec <= 0) return
        val t = object : TimerTask() {
            override fun run() { run(PtzCmd.Drive(0f, 0f), from); run(PtzCmd.Zoom(0f), from) }
        }
        moveStop = t
        timer?.schedule(t, (sec.coerceAtMost(60.0) * 1000).toLong())
    }
    @Synchronized private fun disarm() { moveStop?.cancel(); moveStop = null }

    // ------------------------------------------------------------------------------------------------ WS-Discovery
    private fun scopes() = listOf("onvif://www.onvif.org/type/video_encoder", "onvif://www.onvif.org/type/ptz", "onvif://www.onvif.org/type/Network_Video_Transmitter",
        "onvif://www.onvif.org/Profile/Streaming", "onvif://www.onvif.org/name/BMPCC_Control", "onvif://www.onvif.org/hardware/BMPCC4K", "onvif://www.onvif.org/location/")

    private fun discoveryBody(ip: String) = "<d:ProbeMatch><wsa:EndpointReference><wsa:Address>urn:uuid:${host.uuid}</wsa:Address></wsa:EndpointReference><d:Types>dn:NetworkVideoTransmitter tds:Device</d:Types>" +
        "<d:Scopes>${scopes().joinToString(" ")}</d:Scopes><d:XAddrs>http://$ip:$httpPort/onvif/device_service</d:XAddrs><d:MetadataVersion>1</d:MetadataVersion></d:ProbeMatch>"

    private fun discoveryEnvelope(action: String, relatesTo: String?, to: String, body: String) = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>" +
        "<SOAP-ENV:Envelope xmlns:SOAP-ENV=\"http://www.w3.org/2003/05/soap-envelope\" xmlns:wsa=\"http://schemas.xmlsoap.org/ws/2004/08/addressing\" xmlns:d=\"http://schemas.xmlsoap.org/ws/2005/04/discovery\" " +
        "xmlns:dn=\"http://www.onvif.org/ver10/network/wsdl\" xmlns:tds=\"http://www.onvif.org/ver10/device/wsdl\"><SOAP-ENV:Header><wsa:MessageID>urn:uuid:${UUID.randomUUID()}</wsa:MessageID>" +
        (relatesTo?.let { "<wsa:RelatesTo>${x(it)}</wsa:RelatesTo>" } ?: "") + "<wsa:To>$to</wsa:To><wsa:Action>http://schemas.xmlsoap.org/ws/2005/04/discovery/$action</wsa:Action>" +
        "<d:AppSequence InstanceId=\"$instance\" MessageNumber=\"${msgNo.incrementAndGet()}\"/></SOAP-ENV:Header><SOAP-ENV:Body>$body</SOAP-ENV:Body></SOAP-ENV:Envelope>"

    /** Відповідь на пошук камер (Probe) — або null, якщо питають не про нас. */
    fun probeReply(request: String, ip: String): String? {
        if (!request.contains("Probe")) return null
        val doc = MiniXml.parse(request) ?: return null
        val probe = doc.child("Body")?.child("Probe") ?: return null
        val types = probe.child("Types")?.text.orEmpty()
        // шукають камеру (NetworkVideoTransmitter чи ONVIF Device) або будь-що; принтерам і Windows («wsdp:Device») не відповідаємо
        val camera = types.isBlank() || types.contains("NetworkVideoTransmitter") || (types.contains("Device") && request.contains("onvif.org/ver10/device"))
        if (!camera) return null
        val id = doc.child("Header")?.child("MessageID")?.text
        return discoveryEnvelope("ProbeMatches", id, "http://schemas.xmlsoap.org/ws/2004/08/addressing/role/anonymous", "<d:ProbeMatches>${discoveryBody(ip)}</d:ProbeMatches>")
    }

    private fun discoveryLoop(s: MulticastSocket) {
        val buf = ByteArray(8192)
        while (running) {
            val p = DatagramPacket(buf, buf.size)
            try { s.receive(p) } catch (e: IOException) { if (!running || s.isClosed) break; Thread.sleep(100); continue }
            val ip = localFor(p.address) ?: continue
            val reply = try { probeReply(String(p.data, p.offset, p.length, Charsets.UTF_8), ip) } catch (e: Exception) { null } ?: continue
            val from = p.address.hostAddress
            // камери в мережі шукає що завгодно (і програми на цьому ж комп’ютері — цілодобово), тож пошук — ще не «пульт
            // на зв’язку», а в журналі досить одного рядка на годину
            once(from, w("ONVIF: хтось шукає камери в мережі — відповіли", "ONVIF: someone searches the network for cameras — answered", "ONVIF: кто-то ищет камеры в сети — ответили"), true, 3_600_000)
            val bytes = reply.toByteArray(Charsets.UTF_8)
            runCatching { s.send(DatagramPacket(bytes, bytes.size, p.socketAddress)) }
        }
    }

    /** Hello / Bye у всі мережі: пульт, що слухає, дізнається одразу. */
    private fun announceAll(kind: String) {
        val m = discovery ?: return
        for (ni in lanInterfaces()) {
            val ip = ni.inetAddresses.toList().filterIsInstance<Inet4Address>().firstOrNull { it.isSiteLocalAddress }?.hostAddress ?: continue
            val body = if (kind == "Hello") "<d:Hello><wsa:EndpointReference><wsa:Address>urn:uuid:${host.uuid}</wsa:Address></wsa:EndpointReference><d:Types>dn:NetworkVideoTransmitter tds:Device</d:Types>" +
                "<d:Scopes>${scopes().joinToString(" ")}</d:Scopes><d:XAddrs>http://$ip:$httpPort/onvif/device_service</d:XAddrs><d:MetadataVersion>1</d:MetadataVersion></d:Hello>"
            else "<d:Bye><wsa:EndpointReference><wsa:Address>urn:uuid:${host.uuid}</wsa:Address></wsa:EndpointReference></d:Bye>"
            val bytes = discoveryEnvelope(kind, null, "urn:schemas-xmlsoap-org:ws:2005:04:discovery", body).toByteArray(Charsets.UTF_8)
            runCatching { m.networkInterface = ni; m.send(DatagramPacket(bytes, bytes.size, InetAddress.getByName(DISCOVERY_ADDR), DISCOVERY_PORT)) }
        }
    }

    private fun lanInterfaces(): List<NetworkInterface> = try {
        NetworkInterface.getNetworkInterfaces().toList().filter { n -> n.isUp && !n.isLoopback && n.supportsMulticast() && n.inetAddresses.toList().any { it is Inet4Address && it.isSiteLocalAddress } }
    } catch (e: Exception) { emptyList() }

    /** Наша адреса в тій мережі, звідки питають. */
    private fun localFor(to: InetAddress): String? = try { DatagramSocket().use { it.connect(to, DISCOVERY_PORT); it.localAddress.hostAddress.takeIf { a -> a != "0.0.0.0" } } } catch (e: Exception) { null }

    private fun mac(ip: String): String = try {
        NetworkInterface.getByInetAddress(InetAddress.getByName(ip))?.hardwareAddress?.joinToString(":") { "%02x".format(it) } ?: "00:00:00:00:00:00"
    } catch (e: Exception) { "00:00:00:00:00:00" }

    // ------------------------------------------------------------------------------------------------ дрібне
    private fun envelope(soap11: Boolean, body: String) = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><SOAP-ENV:Envelope xmlns:SOAP-ENV=\"" +
        (if (soap11) "http://schemas.xmlsoap.org/soap/envelope/" else "http://www.w3.org/2003/05/soap-envelope") +
        "\" xmlns:tds=\"http://www.onvif.org/ver10/device/wsdl\" xmlns:trt=\"http://www.onvif.org/ver10/media/wsdl\" xmlns:tptz=\"http://www.onvif.org/ver20/ptz/wsdl\" " +
        "xmlns:timg=\"http://www.onvif.org/ver20/imaging/wsdl\" xmlns:tt=\"http://www.onvif.org/ver10/schema\" xmlns:ter=\"http://www.onvif.org/ver10/error\"><SOAP-ENV:Body>$body</SOAP-ENV:Body></SOAP-ENV:Envelope>"

    private fun fault(soap11: Boolean, subcode: String, reason: String, sender: Boolean): Pair<Int, String> {
        val body = if (soap11) "<SOAP-ENV:Fault><faultcode>SOAP-ENV:${if (sender) "Client" else "Server"}</faultcode><faultstring>${x(reason)}</faultstring></SOAP-ENV:Fault>"
        else "<SOAP-ENV:Fault><SOAP-ENV:Code><SOAP-ENV:Value>SOAP-ENV:${if (sender) "Sender" else "Receiver"}</SOAP-ENV:Value><SOAP-ENV:Subcode><SOAP-ENV:Value>$subcode</SOAP-ENV:Value></SOAP-ENV:Subcode></SOAP-ENV:Code>" +
            "<SOAP-ENV:Reason><SOAP-ENV:Text xml:lang=\"en\">${x(reason)}</SOAP-ENV:Text></SOAP-ENV:Reason></SOAP-ENV:Fault>"
        return (if (sender) 400 else 500) to envelope(soap11, body)
    }

    private fun x(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
    private fun f(v: Float) = String.format(Locale.ROOT, "%.3f", v.coerceIn(-1f, 1f))
    private fun utc() = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.ROOT).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.format(java.util.Date())
    private fun XmlNode.num(a: String): Float = (attr(a)?.toFloatOrNull() ?: 0f).coerceIn(-1f, 1f)
    private fun seconds(d: String): Double? {
        val m = Regex("P(?:\\d+D)?T(?:(\\d+)H)?(?:(\\d+)M)?(?:(\\d+(?:\\.\\d+)?)S)?").matchEntire(d.trim()) ?: return null
        fun g(i: Int) = m.groupValues[i].toDoubleOrNull() ?: 0.0
        return g(1) * 3600 + g(2) * 60 + g(3)
    }

    companion object {
        const val PRESETS = 10
        const val DISCOVERY_PORT = 3702
        const val DISCOVERY_ADDR = "239.255.255.250"
        /** HTTP: 8899 — звичний порт ONVIF; 80 — щоб пульт, доданий вручну, теж достукався (якщо порт вільний). */
        val PORTS = listOf(8899, 80)
        private const val MAX_BODY = 65536
        private val MOVES = setOf("ContinuousMove", "Stop", "GotoPreset", "SetPreset", "RemovePreset", "Move", "SetImagingSettings", "GetStatus")
    }
}

// ---------------------------------------------------------------------------------------------------- маленький XML
/** Лише те, що треба SOAP: елементи з просторами назв, атрибути, текст. (У пакунку програми немає модуля java.xml.) */
class XmlNode(val name: String, val ns: String, private val attrs: Map<String, String>) {
    val children = ArrayList<XmlNode>()
    internal val raw = StringBuilder()
    val text: String get() = raw.toString().trim()
    fun child(n: String): XmlNode? = children.firstOrNull { it.name == n }
    fun attr(n: String): String? = attrs[n]
}

object MiniXml {
    fun parse(s: String): XmlNode? {
        var i = 0
        val n = s.length
        val stack = ArrayList<Pair<XmlNode, Map<String, String>>>()
        var root: XmlNode? = null
        while (i < n) {
            val lt = s.indexOf('<', i)
            if (lt < 0) break
            if (stack.isNotEmpty() && lt > i) stack.last().first.raw.append(unescape(s.substring(i, lt)))
            if (s.startsWith("<!--", lt)) { val e = s.indexOf("-->", lt + 4); i = if (e < 0) n else e + 3; continue }
            if (s.startsWith("<![CDATA[", lt)) { val e = s.indexOf("]]>", lt + 9); if (e < 0) break; stack.lastOrNull()?.first?.raw?.append(s, lt + 9, e); i = e + 3; continue }
            if (s.startsWith("<?", lt) || s.startsWith("<!", lt)) { val e = s.indexOf('>', lt); i = if (e < 0) n else e + 1; continue }
            var q = ' '; var gt = -1
            for (k in lt + 1 until n) {                        // «>» усередині значення атрибута — не кінець тегу
                val c = s[k]
                if (q != ' ') { if (c == q) q = ' ' } else if (c == '"' || c == '\'') q = c else if (c == '>') { gt = k; break }
            }
            if (gt < 0) break
            var tag = s.substring(lt + 1, gt)
            i = gt + 1
            if (tag.startsWith("/")) { if (stack.isNotEmpty()) stack.removeAt(stack.size - 1); continue }
            val self = tag.endsWith("/")
            if (self) tag = tag.dropLast(1)
            val end = tag.indexOfFirst { it.isWhitespace() }.let { if (it < 0) tag.length else it }
            val qname = tag.substring(0, end)
            val attrs = LinkedHashMap<String, String>()
            for (m in ATTR.findAll(tag, end)) attrs[m.groupValues[1]] = unescape(m.groupValues[2].ifEmpty { m.groupValues[3] })
            val scope = HashMap(stack.lastOrNull()?.second ?: emptyMap())
            for ((k, v) in attrs) if (k == "xmlns") scope[""] = v else if (k.startsWith("xmlns:")) scope[k.substring(6)] = v
            val prefix = qname.substringBefore(':', "")
            val node = XmlNode(qname.substringAfter(':'), scope[prefix].orEmpty(), attrs.filterKeys { !it.startsWith("xmlns") }.mapKeys { it.key.substringAfter(':') })
            if (stack.isNotEmpty()) stack.last().first.children += node else if (root == null) root = node
            if (!self) { if (stack.size >= 64) return null; stack += node to scope }
        }
        return root
    }
    private val ATTR = Regex("""([\w:.\-]+)\s*=\s*(?:"([^"]*)"|'([^']*)')""")
    private fun unescape(s: String) = if ('&' !in s) s else s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&")
}
