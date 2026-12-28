package com.vn2000.survey.io

import android.graphics.Color
import com.vn2000.survey.geo.Vn2000Params
import com.vn2000.survey.geo.Vn2000Projection
import com.vn2000.survey.geo.Wgs84Coord
import com.vn2000.survey.model.ImportedLayer
import com.vn2000.survey.model.StyledImportedLine
import com.vn2000.survey.model.StyledImportedPoint
import com.vn2000.survey.model.StyledImportedPolygon
import com.vn2000.survey.model.SurveyPoint
import com.vn2000.survey.model.SurveyTrack
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.BufferedReader
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.math.abs

object FormatHandlers {

    private fun fmt3(v: Double): String = String.format(Locale.US, "%.3f", v)
    private fun fmt6(v: Double): String = String.format(Locale.US, "%.6f", v)
    private fun fmtTime(ts: Long): String = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(ts))

    private fun toCadXY(xNorthing: Double, yEasting: Double, params: Vn2000Params): Pair<Double, Double> {
        return if (params.cadSwapXY) Pair(yEasting, xNorthing) else Pair(xNorthing, yEasting)
    }

    private fun fromCadXY(cadX: Double, cadY: Double, params: Vn2000Params): Pair<Double, Double> {
        return if (params.cadSwapXY) Pair(cadY, cadX) else Pair(cadX, cadY)
    }

    // KML color is aabbggrr -> Android ARGB is aarrggbb
    fun parseKmlColor(rawHex: String?, defaultColor: Int): Int {
        if (rawHex.isNullOrBlank()) return defaultColor
        val hex = rawHex.trim().removePrefix("#")
        return try {
            when (hex.length) {
                8 -> {
                    val a = hex.substring(0, 2).toInt(16)
                    val b = hex.substring(2, 4).toInt(16)
                    val g = hex.substring(4, 6).toInt(16)
                    val r = hex.substring(6, 8).toInt(16)
                    Color.argb(a, r, g, b)
                }
                6 -> {
                    val b = hex.substring(0, 2).toInt(16)
                    val g = hex.substring(2, 4).toInt(16)
                    val r = hex.substring(4, 6).toInt(16)
                    Color.argb(255, r, g, b)
                }
                else -> defaultColor
            }
        } catch (_: Exception) {
            defaultColor
        }
    }

    private data class KmlStyleDef(
        var lineColor: Int? = null,
        var lineWidth: Float? = null,
        var polyColor: Int? = null,
        var polyFill: Boolean = true,
        var polyOutline: Boolean = true,
        var iconColor: Int? = null
    )

    // ==================== EXPORT DXF (AutoCAD R12 AC1009) ====================
    fun exportDxf(
        points: List<SurveyPoint>,
        tracks: List<SurveyTrack>,
        params: Vn2000Params
    ): String {
        val sb = StringBuilder()
        sb.append("0\r\nSECTION\r\n2\r\nHEADER\r\n")
        sb.append("9\r\n\$ACADVER\r\n1\r\nAC1009\r\n")
        sb.append("0\r\nENDSEC\r\n")

        sb.append("0\r\nSECTION\r\n2\r\nTABLES\r\n")
        sb.append("0\r\nTABLE\r\n2\r\nLAYER\r\n70\r\n4\r\n")
        appendDxfLayer(sb, "DIEM_KHAO_SAT", 1)
        appendDxfLayer(sb, "TEN_DIEM", 2)
        appendDxfLayer(sb, "TUYEN_TRACKING", 3)
        appendDxfLayer(sb, "VUNG_DO", 5)
        sb.append("0\r\nENDTAB\r\n0\r\nENDSEC\r\n")

        sb.append("0\r\nSECTION\r\n2\r\nENTITIES\r\n")

        for (pt in points) {
            val vn = Vn2000Projection.wgs84ToVn2000(pt.lat, pt.lon, pt.alt, params)
            val (cx, cy) = toCadXY(vn.xNorthing, vn.yEasting, params)
            sb.append("0\r\nPOINT\r\n8\r\nDIEM_KHAO_SAT\r\n")
            sb.append("10\r\n${fmt3(cx)}\r\n20\r\n${fmt3(cy)}\r\n30\r\n${fmt3(pt.alt)}\r\n")
            val safeName = sanitizeAscii(pt.name)
            sb.append("0\r\nTEXT\r\n8\r\nTEN_DIEM\r\n")
            sb.append("10\r\n${fmt3(cx + 1.0)}\r\n20\r\n${fmt3(cy + 1.0)}\r\n30\r\n${fmt3(pt.alt)}\r\n")
            sb.append("40\r\n2.5\r\n1\r\n$safeName\r\n")
        }

        for (trk in tracks) {
            if (trk.points.size < 2) continue
            val layer = if (trk.isPolygon) "VUNG_DO" else "TUYEN_TRACKING"
            val flag70 = if (trk.isPolygon) 9 else 8
            sb.append("0\r\nPOLYLINE\r\n8\r\n$layer\r\n66\r\n1\r\n10\r\n0.0\r\n20\r\n0.0\r\n30\r\n0.0\r\n70\r\n$flag70\r\n")
            for (tp in trk.points) {
                val vn = Vn2000Projection.wgs84ToVn2000(tp.lat, tp.lon, tp.alt, params)
                val (cx, cy) = toCadXY(vn.xNorthing, vn.yEasting, params)
                sb.append("0\r\nVERTEX\r\n8\r\n$layer\r\n")
                sb.append("10\r\n${fmt3(cx)}\r\n20\r\n${fmt3(cy)}\r\n30\r\n${fmt3(tp.alt)}\r\n70\r\n32\r\n")
            }
            sb.append("0\r\nSEQEND\r\n8\r\n$layer\r\n")
        }

        sb.append("0\r\nENDSEC\r\n0\r\nEOF\r\n")
        return sb.toString()
    }

    private fun appendDxfLayer(sb: StringBuilder, name: String, color: Int) {
        sb.append("0\r\nLAYER\r\n2\r\n$name\r\n70\r\n0\r\n62\r\n$color\r\n6\r\nCONTINUOUS\r\n")
    }

    private fun sanitizeAscii(s: String): String {
        val map = mapOf(
            'à' to 'a', 'á' to 'a', 'ả' to 'a', 'ã' to 'a', 'ạ' to 'a',
            'ă' to 'a', 'ằ' to 'a', 'ắ' to 'a', 'ẳ' to 'a', 'ẵ' to 'a', 'ặ' to 'a',
            'â' to 'a', 'ầ' to 'a', 'ấ' to 'a', 'ẩ' to 'a', 'ẫ' to 'a', 'ậ' to 'a',
            'đ' to 'd', 'Đ' to 'D',
            'è' to 'e', 'é' to 'e', 'ẻ' to 'e', 'ẽ' to 'e', 'ẹ' to 'e',
            'ê' to 'e', 'ề' to 'e', 'ế' to 'e', 'ể' to 'e', 'ễ' to 'e', 'ệ' to 'e',
            'ì' to 'i', 'í' to 'i', 'ỉ' to 'i', 'ĩ' to 'i', 'ị' to 'i',
            'ò' to 'o', 'ó' to 'o', 'ỏ' to 'o', 'õ' to 'o', 'ọ' to 'o',
            'ô' to 'o', 'ồ' to 'o', 'ố' to 'o', 'ổ' to 'o', 'ỗ' to 'o', 'ộ' to 'o',
            'ơ' to 'o', 'ờ' to 'o', 'ớ' to 'o', 'ở' to 'o', 'ỡ' to 'o', 'ợ' to 'o',
            'ù' to 'u', 'ú' to 'u', 'ủ' to 'u', 'ũ' to 'u', 'ụ' to 'u',
            'ư' to 'u', 'ừ' to 'u', 'ứ' to 'u', 'ử' to 'u', 'ữ' to 'u', 'ự' to 'u',
            'ỳ' to 'y', 'ý' to 'y', 'ỷ' to 'y', 'ỹ' to 'y', 'ỵ' to 'y',
            'À' to 'A', 'Á' to 'A', 'Ả' to 'A', 'Ã' to 'A', 'Ạ' to 'A',
            'Ă' to 'A', 'Ằ' to 'A', 'Ắ' to 'A', 'Ẳ' to 'A', 'Ẵ' to 'A', 'Ặ' to 'A',
            'Â' to 'A', 'Ầ' to 'A', 'Ấ' to 'A', 'Ẩ' to 'A', 'Ẫ' to 'A', 'Ậ' to 'A',
            'È' to 'E', 'É' to 'E', 'Ẻ' to 'E', 'Ẽ' to 'E', 'Ẹ' to 'E',
            'Ê' to 'E', 'Ề' to 'E', 'Ế' to 'E', 'Ể' to 'E', 'Ễ' to 'E', 'Ệ' to 'E',
            'Ì' to 'I', 'Í' to 'I', 'Ỉ' to 'I', 'Ĩ' to 'I', 'Ị' to 'I',
            'Ò' to 'O', 'Ó' to 'O', 'Ỏ' to 'O', 'Õ' to 'O', 'Ọ' to 'O',
            'Ô' to 'O', 'Ồ' to 'O', 'Ố' to 'O', 'Ổ' to 'O', 'Ỗ' to 'O', 'Ộ' to 'O',
            'Ơ' to 'O', 'Ờ' to 'O', 'Ớ' to 'O', 'Ở' to 'O', 'Ỡ' to 'O', 'Ợ' to 'O',
            'Ù' to 'U', 'Ú' to 'U', 'Ủ' to 'U', 'Ũ' to 'U', 'Ụ' to 'U',
            'Ư' to 'U', 'Ừ' to 'U', 'Ứ' to 'U', 'Ử' to 'U', 'Ữ' to 'U', 'Ự' to 'U',
            'Ỳ' to 'Y', 'Ý' to 'Y', 'Ỷ' to 'Y', 'Ỹ' to 'Y', 'Ỵ' to 'Y'
        )
        return s.map { map[it] ?: if (it.code in 32..126) it else '_' }.joinToString("")
    }

    private fun aciToColor(aci: Int): Int = when (aci) {
        1 -> Color.RED
        2 -> Color.YELLOW
        3 -> Color.GREEN
        4 -> Color.CYAN
        5 -> Color.parseColor("#2979FF")
        6 -> Color.MAGENTA
        7 -> Color.WHITE
        8, 9 -> Color.LTGRAY
        30, 40 -> Color.parseColor("#FF9100")
        else -> Color.parseColor("#00E5FF")
    }

    // ==================== IMPORT DXF ====================
    fun importDxf(input: InputStream, params: Vn2000Params, layerName: String): ImportedLayer {
        val points = mutableListOf<StyledImportedPoint>()
        val lines = mutableListOf<StyledImportedLine>()
        val polygons = mutableListOf<StyledImportedPolygon>()

        val reader = BufferedReader(InputStreamReader(input, Charsets.UTF_8))
        var inEntities = false
        var currentEntity = ""
        var inPolyline = false
        var polyClosed = false
        var polyColor = Color.parseColor("#00E5FF")
        val polyVerts = mutableListOf<Wgs84Coord>()

        var x1 = Double.NaN; var y1 = Double.NaN; var z1 = 0.0
        var x2 = Double.NaN; var y2 = Double.NaN; var z2 = 0.0
        var textStr = ""
        var entColor = Color.parseColor("#00E5FF")
        var lwClosed = false
        val lwVerts = mutableListOf<Wgs84Coord>()
        var lwCurX = Double.NaN

        fun convertCad(cx: Double, cy: Double, cz: Double): Wgs84Coord? {
            if (cx.isNaN() || cy.isNaN()) return null
            val (xn, ye) = fromCadXY(cx, cy, params)
            if (xn < 500000.0 || xn > 3000000.0 || ye < 100000.0 || ye > 1200000.0) return null
            return Vn2000Projection.vn2000ToWgs84(xn, ye, cz, params)
        }

        fun flushEntity() {
            when (currentEntity) {
                "POINT" -> {
                    convertCad(x1, y1, z1)?.let { w ->
                        points.add(StyledImportedPoint(SurveyPoint(name = "DXF_${points.size + 1}", lat = w.lat, lon = w.lon, alt = w.alt), entColor))
                    }
                }
                "TEXT", "MTEXT" -> {
                    if (textStr.isNotBlank()) {
                        convertCad(x1, y1, z1)?.let { w ->
                            points.add(StyledImportedPoint(SurveyPoint(name = textStr.trim(), lat = w.lat, lon = w.lon, alt = w.alt), entColor))
                        }
                    }
                }
                "LINE" -> {
                    val p1 = convertCad(x1, y1, z1)
                    val p2 = convertCad(x2, y2, z2)
                    if (p1 != null && p2 != null) lines.add(StyledImportedLine("LINE_${lines.size + 1}", listOf(p1, p2), entColor, 4.5f))
                }
                "LWPOLYLINE" -> {
                    if (lwVerts.size >= 2) {
                        if (lwClosed && lwVerts.size >= 3) {
                            val fill = Color.argb(55, Color.red(entColor), Color.green(entColor), Color.blue(entColor))
                            polygons.add(StyledImportedPolygon("POLY_${polygons.size + 1}", lwVerts.toList(), entColor, fill, 4.5f))
                        } else {
                            lines.add(StyledImportedLine("PL_${lines.size + 1}", lwVerts.toList(), entColor, 4.5f))
                        }
                    }
                }
                "VERTEX" -> {
                    if (inPolyline) convertCad(x1, y1, z1)?.let { polyVerts.add(it) }
                }
            }
            x1 = Double.NaN; y1 = Double.NaN; z1 = 0.0
            x2 = Double.NaN; y2 = Double.NaN; z2 = 0.0
            textStr = ""
            entColor = Color.parseColor("#00E5FF")
            lwClosed = false
            lwVerts.clear()
            lwCurX = Double.NaN
        }

        while (true) {
            val codeLine = reader.readLine() ?: break
            val valLine = reader.readLine() ?: break
            val code = codeLine.trim().toIntOrNull() ?: continue
            val value = valLine.trim()

            if (code == 2 && value == "ENTITIES") {
                inEntities = true
                continue
            }
            if (inEntities && code == 0 && value == "ENDSEC") {
                flushEntity()
                break
            }
            if (!inEntities) continue

            if (code == 0) {
                flushEntity()
                when (value) {
                    "POLYLINE" -> {
                        inPolyline = true
                        polyClosed = false
                        polyColor = Color.parseColor("#00E5FF")
                        polyVerts.clear()
                        currentEntity = "POLYLINE"
                    }
                    "SEQEND" -> {
                        if (inPolyline && polyVerts.size >= 2) {
                            if (polyClosed && polyVerts.size >= 3) {
                                val fill = Color.argb(55, Color.red(polyColor), Color.green(polyColor), Color.blue(polyColor))
                                polygons.add(StyledImportedPolygon("POLY_${polygons.size + 1}", polyVerts.toList(), polyColor, fill, 4.5f))
                            } else {
                                lines.add(StyledImportedLine("PL_${lines.size + 1}", polyVerts.toList(), polyColor, 4.5f))
                            }
                        }
                        inPolyline = false
                        polyVerts.clear()
                        currentEntity = ""
                    }
                    else -> currentEntity = value
                }
                continue
            }

            if (code == 62) {
                val c = aciToColor(value.toIntOrNull() ?: 4)
                if (currentEntity == "POLYLINE") polyColor = c else entColor = c
            }

            when (currentEntity) {
                "POLYLINE" -> {
                    if (code == 70) polyClosed = ((value.toIntOrNull() ?: 0) and 1) != 0
                }
                "LWPOLYLINE" -> {
                    when (code) {
                        70 -> lwClosed = ((value.toIntOrNull() ?: 0) and 1) != 0
                        10 -> lwCurX = value.toDoubleOrNull() ?: Double.NaN
                        20 -> {
                            val cy = value.toDoubleOrNull() ?: Double.NaN
                            if (!lwCurX.isNaN() && !cy.isNaN()) {
                                convertCad(lwCurX, cy, 0.0)?.let { lwVerts.add(it) }
                                lwCurX = Double.NaN
                            }
                        }
                    }
                }
                "POINT", "LINE", "VERTEX", "TEXT", "MTEXT" -> {
                    when (code) {
                        10 -> x1 = value.toDoubleOrNull() ?: Double.NaN
                        20 -> y1 = value.toDoubleOrNull() ?: Double.NaN
                        30 -> z1 = value.toDoubleOrNull() ?: 0.0
                        11 -> x2 = value.toDoubleOrNull() ?: Double.NaN
                        21 -> y2 = value.toDoubleOrNull() ?: Double.NaN
                        31 -> z2 = value.toDoubleOrNull() ?: 0.0
                        1 -> textStr = value
                    }
                }
            }
        }
        return ImportedLayer(name = layerName, points = points, lines = lines, polygons = polygons)
    }

    // ==================== EXPORT KML & KMZ ====================
    private fun escapeXml(s: String): String = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")

    fun exportKml(
        points: List<SurveyPoint>,
        tracks: List<SurveyTrack>,
        params: Vn2000Params,
        forKmzPhotos: Boolean = false
    ): String {
        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        sb.append("<kml xmlns=\"http://www.opengis.net/kml/2.2\">\n<Document>\n")
        sb.append("  <name>VN2000 Survey - ${escapeXml(params.zoneName)}</name>\n")
        sb.append("  <Style id=\"ptStyle\"><IconStyle><color>ff0000ff</color><scale>1.1</scale></IconStyle></Style>\n")
        sb.append("  <Style id=\"trkStyle\"><LineStyle><color>ff00ff00</color><width>3</width></LineStyle></Style>\n")
        sb.append("  <Style id=\"polyStyle\"><LineStyle><color>ff00aaff</color><width>3</width></LineStyle><PolyStyle><color>5500aaff</color></PolyStyle></Style>\n")

        if (points.isNotEmpty()) {
            sb.append("  <Folder><name>Diem khao sat</name>\n")
            for (pt in points) {
                val vn = Vn2000Projection.wgs84ToVn2000(pt.lat, pt.lon, pt.alt, params)
                val desc = StringBuilder()
                desc.append("Hệ: ${params.zoneName}<br/>")
                desc.append("X (Bắc): ${fmt3(vn.xNorthing)} m<br/>")
                desc.append("Y (Đông): ${fmt3(vn.yEasting)} m<br/>")
                desc.append("H (Cao độ): ${fmt3(pt.alt)} m<br/>")
                desc.append("Thời gian: ${fmtTime(pt.timestamp)}<br/>")
                if (pt.locationText.isNotBlank()) desc.append("Địa điểm: ${escapeXml(pt.locationText)}<br/>")
                if (pt.note.isNotBlank()) desc.append("Ghi chú: ${escapeXml(pt.note)}<br/>")
                if (forKmzPhotos && pt.photoPath.isNotBlank()) {
                    val f = File(pt.photoPath)
                    if (f.exists()) desc.append("<img src=\"files/${escapeXml(f.name)}\" width=\"340\"/>")
                }
                sb.append("    <Placemark>\n")
                sb.append("      <name>${escapeXml(pt.name)}</name>\n")
                sb.append("      <description><![CDATA[$desc]]></description>\n")
                sb.append("      <styleUrl>#ptStyle</styleUrl>\n")
                sb.append("      <Point><coordinates>${fmt6(pt.lon)},${fmt6(pt.lat)},${fmt3(pt.alt)}</coordinates></Point>\n")
                sb.append("    </Placemark>\n")
            }
            sb.append("  </Folder>\n")
        }

        if (tracks.isNotEmpty()) {
            sb.append("  <Folder><name>Tuyen &amp; Vung do</name>\n")
            for (trk in tracks) {
                if (trk.points.size < 2) continue
                val wgsList = trk.points.map { Wgs84Coord(it.lat, it.lon, it.alt) }
                val len = Vn2000Projection.polylineLengthVn2000(wgsList, params)
                val desc = StringBuilder()
                desc.append("Số đỉnh: ${trk.points.size}<br/>")
                desc.append("Chiều dài (VN-2000): ${fmt3(len)} m<br/>")
                if (trk.isPolygon && trk.points.size >= 3) {
                    val area = Vn2000Projection.polygonAreaVn2000(wgsList, params)
                    desc.append("Diện tích (VN-2000): ${fmt3(area)} m² (${String.format(Locale.US, "%.4f", area / 10000.0)} ha)<br/>")
                }
                sb.append("    <Placemark>\n")
                sb.append("      <name>${escapeXml(trk.name)}</name>\n")
                sb.append("      <description><![CDATA[$desc]]></description>\n")
                sb.append("      <styleUrl>${if (trk.isPolygon) "#polyStyle" else "#trkStyle"}</styleUrl>\n")
                val coords = trk.points.joinToString(" ") { "${fmt6(it.lon)},${fmt6(it.lat)},${fmt3(it.alt)}" }
                if (trk.isPolygon && trk.points.size >= 3) {
                    val first = trk.points.first()
                    val closed = "$coords ${fmt6(first.lon)},${fmt6(first.lat)},${fmt3(first.alt)}"
                    sb.append("      <Polygon><outerBoundaryIs><LinearRing><coordinates>$closed</coordinates></LinearRing></outerBoundaryIs></Polygon>\n")
                } else {
                    sb.append("      <LineString><tessellate>1</tessellate><coordinates>$coords</coordinates></LineString>\n")
                }
                sb.append("    </Placemark>\n")
            }
            sb.append("  </Folder>\n")
        }

        sb.append("</Document>\n</kml>\n")
        return sb.toString()
    }

    fun exportKmz(
        out: OutputStream,
        points: List<SurveyPoint>,
        tracks: List<SurveyTrack>,
        params: Vn2000Params
    ) {
        ZipOutputStream(out).use { zos ->
            val kmlBytes = exportKml(points, tracks, params, forKmzPhotos = true).toByteArray(Charsets.UTF_8)
            zos.putNextEntry(ZipEntry("doc.kml"))
            zos.write(kmlBytes)
            zos.closeEntry()

            val addedNames = mutableSetOf<String>()
            for (pt in points) {
                if (pt.photoPath.isNotBlank()) {
                    val f = File(pt.photoPath)
                    if (f.exists() && addedNames.add(f.name)) {
                        zos.putNextEntry(ZipEntry("files/${f.name}"))
                        f.inputStream().use { it.copyTo(zos) }
                        zos.closeEntry()
                    }
                }
            }
        }
    }

    // ==================== IMPORT KML & KMZ (PRESERVING ORIGINAL GOOGLE EARTH COLORS) ====================
    fun importKmz(input: InputStream, layerName: String): ImportedLayer {
        ZipInputStream(input).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory && entry.name.lowercase(Locale.US).endsWith(".kml")) {
                    val baos = ByteArrayOutputStream()
                    zis.copyTo(baos)
                    return importKml(ByteArrayInputStream(baos.toByteArray()), layerName)
                }
                entry = zis.nextEntry
            }
        }
        return ImportedLayer(name = layerName, points = emptyList(), lines = emptyList(), polygons = emptyList())
    }

    fun importKml(input: InputStream, layerName: String): ImportedLayer {
        val rawBytes = input.readBytes()
        val styles = mutableMapOf<String, KmlStyleDef>()
        val styleMaps = mutableMapOf<String, String>()

        // Pass 1: Collect <Style id="..."> and <StyleMap id="...">
        run {
            val factory = XmlPullParserFactory.newInstance()
            factory.isNamespaceAware = false
            val parser = factory.newPullParser()
            parser.setInput(ByteArrayInputStream(rawBytes), "UTF-8")

            var currentStyleId: String? = null
            var currentStyle: KmlStyleDef? = null
            var inLineStyle = false
            var inPolyStyle = false
            var inIconStyle = false

            var currentStyleMapId: String? = null
            var inPair = false
            var pairKey = ""
            var currentTag = ""

            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                when (event) {
                    XmlPullParser.START_TAG -> {
                        val tag = parser.name.lowercase(Locale.US)
                        currentTag = tag
                        when (tag) {
                            "style" -> {
                                val id = parser.getAttributeValue(null, "id")
                                if (!id.isNullOrBlank()) {
                                    currentStyleId = id
                                    currentStyle = KmlStyleDef()
                                }
                            }
                            "linestyle" -> if (currentStyle != null) inLineStyle = true
                            "polystyle" -> if (currentStyle != null) inPolyStyle = true
                            "iconstyle" -> if (currentStyle != null) inIconStyle = true
                            "stylemap" -> currentStyleMapId = parser.getAttributeValue(null, "id")
                            "pair" -> {
                                inPair = true
                                pairKey = ""
                            }
                        }
                    }
                    XmlPullParser.TEXT -> {
                        val txt = parser.text?.trim() ?: ""
                        if (txt.isNotEmpty()) {
                            if (currentStyle != null) {
                                when {
                                    inLineStyle && currentTag == "color" -> currentStyle!!.lineColor = parseKmlColor(txt, Color.YELLOW)
                                    inLineStyle && currentTag == "width" -> currentStyle!!.lineWidth = txt.toFloatOrNull()
                                    inPolyStyle && currentTag == "color" -> currentStyle!!.polyColor = parseKmlColor(txt, Color.argb(90, 0, 200, 255))
                                    inPolyStyle && currentTag == "fill" -> currentStyle!!.polyFill = txt != "0"
                                    inPolyStyle && currentTag == "outline" -> currentStyle!!.polyOutline = txt != "0"
                                    inIconStyle && currentTag == "color" -> currentStyle!!.iconColor = parseKmlColor(txt, Color.YELLOW)
                                }
                            }
                            if (currentStyleMapId != null && inPair) {
                                if (currentTag == "key") pairKey = txt.lowercase(Locale.US)
                                else if (currentTag == "styleurl" && (pairKey == "normal" || pairKey.isEmpty())) {
                                    styleMaps[currentStyleMapId!!] = txt.removePrefix("#")
                                }
                            }
                        }
                    }
                    XmlPullParser.END_TAG -> {
                        val tag = parser.name.lowercase(Locale.US)
                        when (tag) {
                            "style" -> {
                                if (currentStyleId != null && currentStyle != null) {
                                    styles[currentStyleId!!] = currentStyle!!
                                }
                                currentStyleId = null
                                currentStyle = null
                            }
                            "linestyle" -> inLineStyle = false
                            "polystyle" -> inPolyStyle = false
                            "iconstyle" -> inIconStyle = false
                            "stylemap" -> currentStyleMapId = null
                            "pair" -> inPair = false
                        }
                        currentTag = ""
                    }
                }
                event = parser.next()
            }
        }

        fun resolveStyle(styleUrl: String?, inlineStyle: KmlStyleDef?): KmlStyleDef {
            val base = if (!styleUrl.isNullOrBlank()) {
                val key = styleUrl.trim().removePrefix("#")
                val mapped = styleMaps[key] ?: key
                styles[mapped] ?: styles[key]
            } else null

            return KmlStyleDef(
                lineColor = inlineStyle?.lineColor ?: base?.lineColor,
                lineWidth = inlineStyle?.lineWidth ?: base?.lineWidth,
                polyColor = inlineStyle?.polyColor ?: base?.polyColor,
                polyFill = inlineStyle?.polyFill ?: base?.polyFill ?: true,
                polyOutline = inlineStyle?.polyOutline ?: base?.polyOutline ?: true,
                iconColor = inlineStyle?.iconColor ?: base?.iconColor
            )
        }

        // Pass 2: Parse all <Placemark>
        val points = mutableListOf<StyledImportedPoint>()
        val lines = mutableListOf<StyledImportedLine>()
        val polygons = mutableListOf<StyledImportedPolygon>()

        val factory = XmlPullParserFactory.newInstance()
        factory.isNamespaceAware = false
        val parser = factory.newPullParser()
        parser.setInput(ByteArrayInputStream(rawBytes), "UTF-8")

        var inPlacemark = false
        var pmName = ""
        var pmStyleUrl = ""
        var inlineStyle: KmlStyleDef? = null
        var inInlineStyle = false
        var inInlineLine = false
        var inInlinePoly = false
        var inInlineIcon = false
        var geomType = ""
        var currentTag = ""
        var coordBuffer = StringBuilder()
        var inCoordinates = false
        val pendingGeoms = mutableListOf<Pair<String, List<Wgs84Coord>>>()

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    val tag = parser.name.lowercase(Locale.US)
                    currentTag = tag
                    when (tag) {
                        "placemark" -> {
                            inPlacemark = true
                            pmName = ""
                            pmStyleUrl = ""
                            inlineStyle = null
                            inInlineStyle = false
                            geomType = ""
                            pendingGeoms.clear()
                        }
                        "style" -> if (inPlacemark) {
                            inInlineStyle = true
                            if (inlineStyle == null) inlineStyle = KmlStyleDef()
                        }
                        "linestyle" -> if (inInlineStyle) inInlineLine = true
                        "polystyle" -> if (inInlineStyle) inInlinePoly = true
                        "iconstyle" -> if (inInlineStyle) inInlineIcon = true
                        "point" -> if (inPlacemark) geomType = "point"
                        "linestring" -> if (inPlacemark) geomType = "line"
                        "polygon" -> if (inPlacemark) geomType = "polygon"
                        "coordinates" -> if (inPlacemark) {
                            inCoordinates = true
                            coordBuffer = StringBuilder()
                        }
                    }
                }
                XmlPullParser.TEXT -> {
                    val text = parser.text ?: ""
                    if (inPlacemark) {
                        if (inCoordinates) {
                            coordBuffer.append(text)
                        } else if (inInlineStyle && inlineStyle != null) {
                            val t = text.trim()
                            if (t.isNotEmpty()) {
                                when {
                                    inInlineLine && currentTag == "color" -> inlineStyle!!.lineColor = parseKmlColor(t, Color.YELLOW)
                                    inInlineLine && currentTag == "width" -> inlineStyle!!.lineWidth = t.toFloatOrNull()
                                    inInlinePoly && currentTag == "color" -> inlineStyle!!.polyColor = parseKmlColor(t, Color.argb(90, 0, 200, 255))
                                    inInlinePoly && currentTag == "fill" -> inlineStyle!!.polyFill = t != "0"
                                    inInlinePoly && currentTag == "outline" -> inlineStyle!!.polyOutline = t != "0"
                                    inInlineIcon && currentTag == "color" -> inlineStyle!!.iconColor = parseKmlColor(t, Color.YELLOW)
                                }
                            }
                        } else {
                            val t = text.trim()
                            if (t.isNotEmpty()) {
                                if (currentTag == "name" && pmName.isEmpty()) pmName = t
                                else if (currentTag == "styleurl" && pmStyleUrl.isEmpty()) pmStyleUrl = t
                            }
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    val tag = parser.name.lowercase(Locale.US)
                    when (tag) {
                        "coordinates" -> {
                            if (inCoordinates) {
                                val parsed = parseKmlCoords(coordBuffer.toString())
                                if (parsed.isNotEmpty() && geomType.isNotEmpty()) {
                                    pendingGeoms.add(geomType to parsed)
                                }
                                inCoordinates = false
                            }
                        }
                        "style" -> inInlineStyle = false
                        "linestyle" -> inInlineLine = false
                        "polystyle" -> inInlinePoly = false
                        "iconstyle" -> inInlineIcon = false
                        "placemark" -> {
                            val st = resolveStyle(pmStyleUrl, inlineStyle)
                            val lineCol = st.lineColor ?: Color.parseColor("#FFEB3B")
                            val lineW = ((st.lineWidth ?: 2.0f) * 2.2f).coerceIn(2.5f, 12f)
                            val polyCol = st.polyColor ?: Color.argb(75, Color.red(lineCol), Color.green(lineCol), Color.blue(lineCol))
                            val finalPolyFill = if (st.polyFill) polyCol else Color.TRANSPARENT
                            val finalPolyStroke = if (st.polyOutline) lineCol else Color.TRANSPARENT
                            val ptCol = st.iconColor ?: st.lineColor ?: Color.parseColor("#FFD54F")

                            for ((gType, coords) in pendingGeoms) {
                                when (gType) {
                                    "point" -> coords.firstOrNull()?.let { c ->
                                        points.add(
                                            StyledImportedPoint(
                                                SurveyPoint(
                                                    name = pmName.ifBlank { "KML_${points.size + 1}" },
                                                    lat = c.lat,
                                                    lon = c.lon,
                                                    alt = c.alt
                                                ),
                                                colorInt = ptCol
                                            )
                                        )
                                    }
                                    "line" -> if (coords.size >= 2) {
                                        lines.add(
                                            StyledImportedLine(
                                                name = pmName.ifBlank { "Tuyen_KML_${lines.size + 1}" },
                                                coords = coords,
                                                colorInt = lineCol,
                                                strokeWidth = lineW
                                            )
                                        )
                                    }
                                    "polygon" -> if (coords.size >= 3) {
                                        polygons.add(
                                            StyledImportedPolygon(
                                                name = pmName.ifBlank { "Vung_KML_${polygons.size + 1}" },
                                                coords = coords,
                                                strokeColorInt = finalPolyStroke,
                                                fillColorInt = finalPolyFill,
                                                strokeWidth = lineW
                                            )
                                        )
                                    }
                                }
                            }
                            inPlacemark = false
                            pendingGeoms.clear()
                        }
                    }
                    currentTag = ""
                }
            }
            event = parser.next()
        }

        return ImportedLayer(name = layerName, points = points, lines = lines, polygons = polygons)
    }

    private fun parseKmlCoords(raw: String): List<Wgs84Coord> {
        val out = mutableListOf<Wgs84Coord>()
        val tokens = raw.trim().split(Regex("\\s+"))
        for (tok in tokens) {
            val parts = tok.split(",")
            if (parts.size >= 2) {
                val lon = parts[0].toDoubleOrNull()
                val lat = parts[1].toDoubleOrNull()
                val alt = if (parts.size >= 3) parts[2].toDoubleOrNull() ?: 0.0 else 0.0
                if (lat != null && lon != null) out.add(Wgs84Coord(lat, lon, alt))
            }
        }
        return out
    }

    // ==================== EXPORT & IMPORT CSV ====================
    fun exportCsv(
        points: List<SurveyPoint>,
        tracks: List<SurveyTrack>,
        params: Vn2000Params
    ): ByteArray {
        val sb = StringBuilder()
        sb.append("STT,Loai,Ten,X_VN2000_Bac,Y_VN2000_Dong,Z_CaoDo,Lat_WGS84,Lon_WGS84,ThoiGian,DiaDiem,GhiChu,TenAnh\r\n")
        var idx = 1
        for (pt in points) {
            val vn = Vn2000Projection.wgs84ToVn2000(pt.lat, pt.lon, pt.alt, params)
            val photoName = if (pt.photoPath.isNotBlank()) File(pt.photoPath).name else ""
            sb.append("$idx,Diem,${csvEsc(pt.name)},${fmt3(vn.xNorthing)},${fmt3(vn.yEasting)},${fmt3(pt.alt)},${fmt6(pt.lat)},${fmt6(pt.lon)},${fmtTime(pt.timestamp)},${csvEsc(pt.locationText)},${csvEsc(pt.note)},${csvEsc(photoName)}\r\n")
            idx++
        }
        for (trk in tracks) {
            val typeStr = if (trk.isPolygon) "Vung" else "Tuyen"
            for ((j, tp) in trk.points.withIndex()) {
                val vn = Vn2000Projection.wgs84ToVn2000(tp.lat, tp.lon, tp.alt, params)
                sb.append("$idx,$typeStr,${csvEsc("${trk.name}_P${j + 1}")},${fmt3(vn.xNorthing)},${fmt3(vn.yEasting)},${fmt3(tp.alt)},${fmt6(tp.lat)},${fmt6(tp.lon)},${fmtTime(tp.timestamp)},,,\r\n")
                idx++
            }
        }
        val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
        return bom + sb.toString().toByteArray(Charsets.UTF_8)
    }

    private fun csvEsc(s: String): String {
        val clean = s.replace("\"", "\"\"")
        return if (clean.contains(",") || clean.contains("\"") || clean.contains("\n")) "\"$clean\"" else clean
    }

    fun importCsv(input: InputStream, params: Vn2000Params, layerName: String): ImportedLayer {
        val points = mutableListOf<StyledImportedPoint>()
        val reader = BufferedReader(InputStreamReader(input, Charsets.UTF_8))
        while (true) {
            val raw = reader.readLine() ?: break
            val line = raw.trim().removePrefix("\uFEFF")
            if (line.isBlank()) continue
            val sep = when {
                line.contains(";") -> ";"
                line.contains("\t") -> "\t"
                else -> ","
            }
            val cols = line.split(sep).map { it.trim().trim('"') }
            val nums = cols.mapIndexedNotNull { i, s -> s.toDoubleOrNull()?.let { i to it } }
            if (nums.size < 2) continue

            var found: Wgs84Coord? = null
            var name = cols.firstOrNull { it.toDoubleOrNull() == null && it.isNotBlank() } ?: "CSV_${points.size + 1}"

            val xCand = nums.firstOrNull { it.second in 800000.0..2800000.0 }
            val yCand = nums.firstOrNull { it.first != xCand?.first && it.second in 100000.0..950000.0 }
            if (xCand != null && yCand != null) {
                val zCand = nums.firstOrNull { it.first != xCand.first && it.first != yCand.first && abs(it.second) < 5000.0 }?.second ?: 0.0
                found = Vn2000Projection.vn2000ToWgs84(xCand.second, yCand.second, zCand, params)
            } else {
                val latCand = nums.firstOrNull { it.second in 6.0..25.0 }
                val lonCand = nums.firstOrNull { it.first != latCand?.first && it.second in 100.0..115.0 }
                if (latCand != null && lonCand != null) {
                    found = Wgs84Coord(latCand.second, lonCand.second, 0.0)
                }
            }
            if (found != null) {
                if (name.equals("Diem", true) && cols.size > 2 && cols[2].isNotBlank()) name = cols[2]
                points.add(StyledImportedPoint(SurveyPoint(name = name, lat = found.lat, lon = found.lon, alt = found.alt), Color.parseColor("#00E5FF")))
            }
        }
        return ImportedLayer(name = layerName, points = points, lines = emptyList(), polygons = emptyList())
    }
}
