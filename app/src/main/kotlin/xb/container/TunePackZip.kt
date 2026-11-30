package xb.container

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import xb.tune.Platform
import xb.tune.TuneFile
import xb.tune.TunePack

object TunePackZip {
    class NoPack(message: String) : Exception(message)

    private fun packTemplate(pack: DefinitionPack, template: String, app: String): ByteArray {
        val tf = TuneFile.parse(template)
        val platform = Platform.ofMapType(tf.mapType) ?: throw NoPack("Unknown platform: ${tf.mapType}")
        fun need(name: String) = pack.text(name) ?: throw NoPack("Missing $name")
        val files = linkedMapOf(
            TunePack.CONTROL to need("ControlFile_${platform.definition}"),
            TunePack.SCALES to need("ScaleData"),
            TunePack.TEMPLATE to template,
        )
        pack.text("${platform.labelSet}_GroupDes")?.let { files[TunePack.GROUP] = it }
        pack.text("${platform.labelSet}_TabShortName")?.let { files[TunePack.SHORT] = it }
        pack.text("${platform.labelSet}_ParaAndVarDes")?.let { files[TunePack.DESC] = it }
        if (tf.symgu != null) {
            files[TunePack.ATTACHED + TunePack.CONTROL] = need("ControlFile_${Platform.ATTACHED_DEFINITION}")
            val set = Platform.ATTACHED_LABEL_SET
            pack.text("${set}_GroupDes")?.let { files[TunePack.ATTACHED + TunePack.GROUP] = it }
            pack.text("${set}_TabShortName")?.let { files[TunePack.ATTACHED + TunePack.SHORT] = it }
            pack.text("${set}_ParaAndVarDes")?.let { files[TunePack.ATTACHED + TunePack.DESC] = it }
        }
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            z.putNextEntry(ZipEntry(TunePack.MANIFEST))
            val sn = xb.tune.Definitions.parse(files.getValue(TunePack.CONTROL)).serial; val mf = "format=${TunePack.FORMAT}\nplatform=${platform.definition}\nmap_type=${tf.mapType}\nv=${tf.vCode}\nc=${tf.cCode}\ntable_id=${tf.tableId}\nserial=$sn\napp=$app\n"; z.write(mf.toByteArray())
            z.closeEntry()
            for ((k, v) in files) { z.putNextEntry(ZipEntry(k)); z.write(v.toByteArray()); z.closeEntry() }
        }
        return out.toByteArray()
    }

    fun buildFromLocalBytes(pack: DefinitionPack, container: TuneContainer?, raw: ByteArray, app: String): Pair<String, ByteArray> {
        val decrypted = if (TuneContainer.looksEncrypted(raw)) {
            if (container == null) throw NoPack("Tệp map .asx2 này bị mã hóa. Bạn cần Import tệp APK aRacer trong Cài Đặt để tự động bóc tách chìa khóa giải mã.")
            runCatching { container.decrypt(raw) }.getOrElse {
                throw NoPack("Không thể giải mã tệp map V9.asx2 do tệp dùng bộ khóa mã hóa aRacer V9 mới. Hãy nạp tệp APK aRacer mới nhất trong Cài Đặt để cập nhật chìa khóa V9.")
            }
        } else raw
        val template = decrypted.toString(Charsets.UTF_8).removePrefix("\uFEFF")
        val tf = TuneFile.parse(template)
        return "${tf.mapType.trim()}_${tf.tableId.trim()}" to packTemplate(pack, template, app)
    }

    fun buildForEntry(pack: DefinitionPack, container: TuneContainer?, entry: OfficialStock.Entry, mapType: String, tableId: String, app: String): ByteArray {
        val source = OfficialStock.Source.ofMapType(mapType.uppercase()) ?: throw NoPack("Unsupported platform: $mapType")
        val base = try { OfficialStock.baseline(mapType.uppercase(), tableId.trim(), pack, container) }
            catch (e: OfficialStock.NoBaselineException) { throw NoPack(e.message ?: "No stock tune") }
        val url = "https://aracercustomer.com{source.folder}${entry.file}"
        val raw = java.net.URI(url).toURL().openStream().use { it.readBytes() }
        val decrypted = if (TuneContainer.looksEncrypted(raw)) (container ?: throw NoPack("Missing keys")).decrypt(raw) else raw
        val template = decrypted.toString(Charsets.UTF_8).removePrefix("\uFEFF")
        return packTemplate(pack, template, app)
    }

    fun build(pack: DefinitionPack, container: TuneContainer?, mapType: String, tableId: String, app: String): ByteArray {
        if (tableId.isBlank()) throw NoPack("Table ID is blank")
        val base = try { OfficialStock.baseline(mapType.uppercase(), tableId.trim(), pack, container) }
            catch (e: OfficialStock.NoBaselineException) { throw NoPack(e.message ?: "No stock tune") }
        val raw = base.file.readBytes()
        val decrypted = if (TuneContainer.looksEncrypted(raw)) container!!.decrypt(raw) else raw
        val template = decrypted.toString(Charsets.UTF_8).removePrefix("\uFEFF")
        return packTemplate(pack, template, app)
    }
}




