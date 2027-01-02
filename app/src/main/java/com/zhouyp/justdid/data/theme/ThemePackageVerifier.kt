package com.zhouyp.justdid.data.theme

import com.google.gson.JsonObject
import com.google.gson.JsonElement
import com.zhouyp.justdid.domain.theme.*
import java.io.File
import java.security.MessageDigest
import java.security.AlgorithmParameters
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.PublicKey
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.util.Locale
import java.util.zip.CRC32
import java.util.zip.ZipFile

fun interface ThemeTrust { fun publicKey(keyId: String): PublicKey? }

/** Pack verification independent of storage and UI, reusable for installed directories. */
class ThemePackageVerifier(
    private val trust: ThemeTrust,
    private val appVersionCode: Int,
    private val validator: (ThemeSnapshot) -> Unit
) {
    companion object {
        const val MAX_ARCHIVE = 10 * 1024 * 1024L
        const val MAX_EXPANDED = 30 * 1024 * 1024L
        const val MAX_FILES = 100
        val ID = Regex("[a-z][a-z0-9]*(?:[._-][a-z0-9]+)*")
        private val HEX = Regex("[a-fA-F0-9]{64}")
        fun validPath(path: String): Boolean = path.length in 1..180 &&
            path.split('/').all { it.length in 1..80 && it != "." && it != ".." && it.matches(Regex("[A-Za-z0-9_-][A-Za-z0-9._-]*")) && !it.endsWith(".") }
        private fun sha(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it.toInt() and 255) }
        private fun fileDigest(f: File): String {
            val md = MessageDigest.getInstance("SHA-256")
            f.inputStream().use { ins -> val buf = ByteArray(8192); while (true) { val n=ins.read(buf); if(n<0) break; md.update(buf,0,n) } }
            return md.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
        }
    }
    private fun checkedPath(path: String): String {
        require(validPath(path)) { "非法文件路径" }
        return path
    }
    private fun file(root: File, path: String): File {
        checkedPath(path)
        return File(root, path).also {
            require(it.canonicalFile.path.startsWith(root.canonicalFile.path + File.separator)) { "文件路径逃逸" }
            require(it.absoluteFile.toPath().normalize().toFile() == it.canonicalFile) { "不允许链接" }
        }
    }
    private fun validatePathSet(paths: Collection<String>) {
        val byFolded=mutableMapOf<String,String>();val all=paths.map { it.lowercase(Locale.ROOT) }.toSet()
        require(all.size==paths.size){"重复或大小写冲突路径"}
        for(path in paths){
            val parts=path.split('/')
            for(i in 1..parts.size){val prefix=parts.take(i).joinToString("/");val lower=prefix.lowercase(Locale.ROOT)
                require(byFolded.putIfAbsent(lower,prefix).let { it==null||it==prefix }){"目录大小写冲突"}
                if(i<parts.size) require(lower !in all){"文件和目录冲突"}
            }
        }
    }
    private fun parseManifest(bytes: ByteArray): ThemeManifest {
        val obj = StrictJson.parse(bytes).asJsonObject
        val required = setOf("schemaVersion","homeContractVersion","globalFormat","id","name","author","version","displayVersion","minAppVersionCode","minRendererVersion","requiredCapabilities","global","home","keyId","files")
        require(obj.keySet().containsAll(required) && (obj.keySet() - required).all { it in setOf("diaryTemplates","preview") }) { "清单字段不合法" }
        fun str(o: JsonObject, key: String, max: Int = 180): String {
            val v = o.get(key)
            require(v != null && v.isJsonPrimitive && v.asJsonPrimitive.isString) { "字段类型不合法：$key" }
            return v.asString.also { require(it.length in 1..max && it.none { c -> c.isISOControl() }) { "字段内容不合法：$key" } }
        }
        fun number(o:JsonObject,key:String,max:Long): Long {
            val v=o.get(key); require(v!=null && v.isJsonPrimitive && v.asJsonPrimitive.isNumber){"字段类型不合法：$key"}
            return v.asBigDecimal.longValueExact().also { require(it in 0..max){"字段超限：$key"} }
        }
        fun integer(key:String)=number(obj,key,Int.MAX_VALUE.toLong()).toInt().also { require(it>=1) }
        val id=str(obj,"id",80); require(ID.matches(id) && id!="builtin.v1" && !id.startsWith("builtin.")) { "非法主题 ID" }
        val caps=obj.getAsJsonArray("requiredCapabilities").map { x->
            require(x.isJsonPrimitive && x.asJsonPrimitive.isString); x.asString.also { require(ID.matches(it)&&it.length<=80) }
        }
        require(caps.size==caps.toSet().size && caps.size<=32)
        val listed=obj.getAsJsonArray("files")
        require(listed.size() in 2..(MAX_FILES-2)){"文件清单数量超限"}
        val files=listed.map { x->
            val f=x.asJsonObject; require(f.keySet()==setOf("path","bytes","sha256"))
            val path=checkedPath(str(f,"path"))
            require(path !in setOf("manifest.json","manifest.sig")){"清单不能自我引用"}
            ThemeFile(path,number(f,"bytes",MAX_EXPANDED),str(f,"sha256",64).also { require(HEX.matches(it)) }.lowercase(Locale.ROOT))
        }
        validatePathSet(files.map{it.path}+listOf("manifest.json","manifest.sig"))
        require(files.sumOf { it.bytes }<=MAX_EXPANDED)
        val global=checkedPath(str(obj,"global")); val home=checkedPath(str(obj,"home"))
        require(global=="global.json"&&home=="home.json"){"非法主体模板路径"}
        val diary=obj.get("diaryTemplates")?.let {
            val d=it.asJsonObject; require(d.keySet().all { key->key=="entry"||key=="dayHeader" })
            DiaryTemplates(d.get("dayHeader")?.let { checkedPath(str(d,"dayHeader")).also { path->require(path=="diary/day-header.json") } },d.get("entry")?.let { checkedPath(str(d,"entry")).also { path->require(path=="diary/entry.json") } })
        }
        val preview=obj.get("preview")?.let { checkedPath(str(obj,"preview")).also { path->require(path.startsWith("assets/")) } }
        val declared=files.map { it.path }.toSet()
        val requiredPaths=setOf(global,home)+listOfNotNull(diary?.dayHeader,diary?.entry,preview)
        require(declared.containsAll(requiredPaths)){"清单缺失必要文件"}
        files.forEach {
            require(it.path in requiredPaths || it.path.startsWith("assets/")){"主题包含未声明用途文件"}
            if(it.path.startsWith("assets/"))require(it.path.substringAfterLast('.').lowercase(Locale.ROOT) in setOf("png","webp")){"禁止的资源格式"}
            else require(it.bytes<=StrictJson.MAX_BYTES){"模板超限"}
        }
        return ThemeManifest(integer("schemaVersion"),integer("homeContractVersion"),str(obj,"globalFormat"),id,str(obj,"name",100),str(obj,"author",100),integer("version"),str(obj,"displayVersion",64),integer("minAppVersionCode"),integer("minRendererVersion"),caps.toSet(),global,home,diary,preview,str(obj,"keyId",80),files)
    }
    private fun classifyManifest(m:ThemeManifest,manifest:ByteArray,sig:ByteArray?,allowUnverified:Boolean,onEcdsa:()->Unit = {}):ThemeVerification {
        val verified=sig!=null && sig.size in 8..144 && m.keyId in setOf("official-1","test-1") && runCatching {
            val pk=trust.publicKey(m.keyId) as? ECPublicKey ?: return@runCatching false
            val p256=AlgorithmParameters.getInstance("EC").apply { init(ECGenParameterSpec("secp256r1")) }.getParameterSpec(ECParameterSpec::class.java)
            if(pk.params.curve!=p256.curve||pk.params.generator!=p256.generator||pk.params.order!=p256.order||pk.params.cofactor!=p256.cofactor)return@runCatching false
            onEcdsa()
            Signature.getInstance("SHA256withECDSA").run { initVerify(pk);update(manifest);verify(sig) }
        }.getOrDefault(false)
        val classification=if(!verified) ThemeVerification.UNVERIFIED else if(m.keyId=="official-1")ThemeVerification.VERIFIED_OFFICIAL else ThemeVerification.VERIFIED_TEST
        require(allowUnverified||classification!=ThemeVerification.UNVERIFIED){"Theme signature is not verified"}
        return classification
    }
    private fun validatedManifest(manifest:ByteArray,sig:ByteArray?,allowUnverified:Boolean):Pair<ThemeManifest,ThemeVerification> {
        val m=parseManifest(manifest)
        ThemeCompatibility.validate(m,appVersionCode)
        return m to classifyManifest(m,manifest,sig,allowUnverified)
    }
    /** ZIP central/local headers checked before any extraction; no directories, links, encryption, ZIP64 or split archives. */
    private fun centralNames(b:ByteArray):Set<String> {
        fun u16(p:Int):Int { require(p>=0&&p+2<=b.size);return (b[p].toInt() and 255) or ((b[p+1].toInt() and 255) shl 8) }
        fun u32(p:Int):Long = u16(p).toLong() or (u16(p+2).toLong() shl 16)
        var e=b.size-22
        val lower=maxOf(0,b.size-65557)
        while(e>=lower && !(u32(e)==0x06054b50L && e+22+u16(e+20)==b.size))e--
        require(e>=lower){"非法 ZIP 尾部"}
        require(u16(e+4)==0&&u16(e+6)==0&&u16(e+8)==u16(e+10)){"不支持多卷 ZIP"}
        val n=u16(e+10);require(n in 3..MAX_FILES){"ZIP 文件数量超限"}
        val start=u32(e+16);val size=u32(e+12)
        require(start+size==e.toLong()&&start>=0&&start<=Int.MAX_VALUE){"非法 ZIP 中央目录"}
        var p=start.toInt();val names=linkedSetOf<String>();val folded=hashSetOf<String>()
        fun validateExtra(offset:Int,length:Int){
            var x=offset;val limit=offset+length
            while(x<limit){ require(x+4<=limit);val id=u16(x);val len=u16(x+2);require(id!=1&&x+4+len<=limit){"不支持 ZIP64 或损坏的额外字段"};x+=4+len }
        }
        val ranges=mutableListOf<Pair<Long,Long>>()
        repeat(n){
            require(p+46<=e&&u32(p)==0x02014b50L){"非法 ZIP 项"}
            val flags=u16(p+8);val method=u16(p+10);val compressed=u32(p+20);val plain=u32(p+24)
            require(flags and 0xF7F1==0 && method in setOf(0,8) && plain<=MAX_EXPANDED && compressed<=MAX_ARCHIVE)
            val len=u16(p+28);val extra=u16(p+30);val comment=u16(p+32)
            require(len in 1..180 && p+46+len+extra+comment<=e&&u16(p+34)==0)
            validateExtra(p+46+len,extra)
            val raw=b.copyOfRange(p+46,p+46+len);require(raw.all { it.toInt() in 32..126 })
            val name=checkedPath(String(raw,Charsets.US_ASCII))
            require(names.add(name)&&folded.add(name.lowercase(Locale.ROOT))){"重复或大小写冲突路径"}
            val attr=u32(p+38);val mode=((attr shr 16) and 0xF000).toInt()
            require(mode in setOf(0,0x8000)&&attr and 0x458L==0L){"禁止链接或非普通文件"}
            val offset=u32(p+42);require(offset+30<=start)
            val l=offset.toInt();require(u32(l)==0x04034b50L && u16(l+6)==flags && u16(l+8)==method)
            val localLen=u16(l+26);val localExtra=u16(l+28)
            val data=l.toLong()+30+localLen+localExtra;require(localLen==len&&data+compressed<=start)
            require(b.copyOfRange(l+30,l+30+localLen).contentEquals(raw)){"ZIP 本地路径冲突"}
            validateExtra(l+30+localLen,localExtra)
            val crc=u32(p+16);var itemEnd=data+compressed
            if(flags and 8==0){require(u32(l+14)==crc&&u32(l+18)==compressed&&u32(l+22)==plain){"ZIP 本地内容信息冲突"}}
            else {
                if(itemEnd+4<=start&&u32(itemEnd.toInt())==0x08074b50L)itemEnd+=4
                require(itemEnd+12<=start&&u32(itemEnd.toInt())==crc&&u32(itemEnd.toInt()+4)==compressed&&u32(itemEnd.toInt()+8)==plain){"ZIP 数据描述符冲突"}
                itemEnd+=12
            }
            ranges.add(offset to itemEnd)
            p+=46+len+extra+comment
        }
        require(p==e)
        validatePathSet(names)
        var end=0L
        ranges.sortedBy{it.first}.forEach { (a,z)->require(a==end){"ZIP 项重叠或含隐藏数据"};end=z }
        require(end==start&&u16(e+20)==0){"ZIP 含额外数据"}
        return names
    }
    fun verifyAndExtract(packageFile:File,destination:File,allowUnverified:Boolean=false):ThemeSnapshot {
        require(packageFile.isFile&&packageFile.length() in 1..MAX_ARCHIVE){"主题包大小超限"}
        require(destination.isDirectory&&destination.list()?.isEmpty()==true){"暂存目录非空"}
        val names=centralNames(packageFile.readBytes())
        ZipFile(packageFile).use { zip->
            val entries=zip.entries().toList()
            require(entries.map { it.name }.toSet()==names && entries.size==names.size)
            var total=0L
            fun extract(path:String,max:Long,out:java.io.OutputStream):Pair<Long,String> {
                val item=zip.getEntry(path)?:error("Missing archive member")
                require(!item.isDirectory&&item.size in 0..max)
                val crc=CRC32();val digest=MessageDigest.getInstance("SHA-256")
                var count=0L
                zip.getInputStream(item).use { input->
                    val buf=ByteArray(8192)
                    while(true){val n=input.read(buf);if(n<0)break;count+=n;total+=n
                        require(count<=max&&total<=MAX_EXPANDED){"Archive expansion exceeds limit"}
                        crc.update(buf,0,n);digest.update(buf,0,n);out.write(buf,0,n)
                    }
                    require(count==item.size&&crc.value==item.crc){"Invalid archive member CRC or size"}
                }
                return count to digest.digest().joinToString(""){"%02x".format(it.toInt() and 255)}
            }
            fun read(path:String,max:Long):ByteArray {
                val out=java.io.ByteArrayOutputStream()
                extract(path,max,out)
                return out.toByteArray()
            }
            val manifest=read("manifest.json",StrictJson.MAX_BYTES.toLong());val sig=if("manifest.sig" in names)read("manifest.sig",144) else null
            val (m,_)=validatedManifest(manifest,sig,allowUnverified)
            require(names==m.files.map{it.path}.toSet()+setOf("manifest.json")+listOfNotNull("manifest.sig".takeIf{sig!=null})){"主题目录与清单不一致"}
            file(destination,"manifest.json").writeBytes(manifest);if(sig!=null)file(destination,"manifest.sig").writeBytes(sig)
            for(f in m.files){
                val target=file(destination,f.path);require(target.parentFile!!.mkdirs()||target.parentFile!!.isDirectory)
                val (size,hash)=target.outputStream().use{extract(f.path,f.bytes,it)}
                require(size==f.bytes&&hash==f.sha256){"Theme member hash or size differs from manifest"}
            }
            return verifyInstalled(destination,allowUnverified)
        }
    }
    fun verifyInstalled(directory:File,allowUnverified:Boolean=false,
                        receipt:ThemeValidationReceipt?=null,fastContext:ThemeValidationContext?=null,
                        metrics:(ThemeVerificationMetrics)->Unit = {}):ThemeSnapshot {
        val started=System.nanoTime()
        var path="full";var ecdsa=0;var runtime=0
        var payloadJsonParses=0;var manifestJsonParses=0
        val phaseNs=LongArray(4);var phase=0;var phaseStarted=started
        fun finishPhase(next:Int){
            val now=System.nanoTime()
            if(phase in phaseNs.indices)phaseNs[phase]+=now-phaseStarted
            phase=next;phaseStarted=now
        }
        try{
        require(directory.isDirectory&&directory.absoluteFile.toPath().normalize().toFile()==directory.canonicalFile){"安装目录非法"}
        fun limited(path:String,max:Long):ByteArray=file(directory,path).let {
            require(it.isFile&&it.length() in 0..max)
            it.inputStream().use{stream->
                val out=java.io.ByteArrayOutputStream(); val buf=ByteArray(8192);var count=0L
                while(true){val n=stream.read(buf);if(n<0)break;count+=n;require(count<=max);out.write(buf,0,n)}
                out.toByteArray()
            }
        }
        val manifest=limited("manifest.json",StrictJson.MAX_BYTES.toLong())
        val sigFile=file(directory,"manifest.sig")
        val sig=if(sigFile.exists())limited("manifest.sig",144) else null
        val fingerprint=ThemeFingerprint(sha(manifest),sig?.let(::sha))
        manifestJsonParses++
        val m=parseManifest(manifest)
        ThemeCompatibility.validate(m,appVersionCode)
        // A recognized receipt pins the original manifest/signature even across
        // app upgrades or invalidation. Do not silently bless another version's bytes.
        if(receipt!=null)require(receipt.key==m.key&&receipt.fingerprint==fingerprint){"已安装主题与原验证内容不同"}
        val fast=receipt!=null&&!receipt.invalidated&&fastContext!=null&&receipt.context==fastContext&&when(receipt.verification){
            ThemeVerification.VERIFIED_OFFICIAL->m.keyId=="official-1"&&sig!=null&&fastContext.officialKeySha256!=null
            ThemeVerification.VERIFIED_TEST->m.keyId=="test-1"&&sig!=null&&fastContext.testKeySha256!=null&&fastContext.trustProfile=="debug"
            ThemeVerification.UNVERIFIED->allowUnverified
        }
        finishPhase(1) // manifest, exact fingerprint and compatibility
        val classification=if(fast){path="fast";requireNotNull(receipt).verification}
            else classifyManifest(m,manifest,sig,allowUnverified){ecdsa++}
        require(allowUnverified||classification!=ThemeVerification.UNVERIFIED)
        finishPhase(2) // signature classification (skipped on fast path)
        val names=linkedSetOf<String>(); var total=0L;var directoryCount=0
        fun walk(parent:File, prefix:String,depth:Int){
            require(depth<=20&&++directoryCount<=MAX_FILES)
            for(child in parent.listFiles()?:error("读取主题失败")){
                val relative=if(prefix.isEmpty())child.name else "$prefix/${child.name}"
                require(file(directory,relative)==child.absoluteFile)
                if(child.isDirectory){walk(child,relative,depth+1);require(child.list()?.isNotEmpty()==true)}
                else {require(child.isFile);total+=child.length();require(total<=MAX_EXPANDED&&names.size<MAX_FILES);names.add(relative)}
            }
        }
        walk(directory,"",0)
        require(names==m.files.map{it.path}.toSet()+setOf("manifest.json")+listOfNotNull("manifest.sig".takeIf{sig!=null}))
        val jsonContents=mutableMapOf<String,String>()
        for(f in m.files){
            val actual=file(directory,f.path);require(actual.length()==f.bytes){"主题文件损坏"}
            if(!f.path.startsWith("assets/")){
                val bytes=limited(f.path,StrictJson.MAX_BYTES.toLong())
                require(bytes.size.toLong()==f.bytes&&sha(bytes)==f.sha256){"主题文件损坏"}
                jsonContents[f.path]=StrictJson.decode(bytes)
            }else require(fileDigest(actual)==f.sha256){"主题文件损坏"}
        }
        val snapshot=ThemeSnapshot(m.key,m,jsonContents.getValue(m.global),jsonContents.getValue(m.home),
            m.diaryTemplates?.dayHeader?.let(jsonContents::getValue),m.diaryTemplates?.entry?.let(jsonContents::getValue),
            File(directory,"assets").takeIf{it.isDirectory},classification,fingerprint)
        // Every declaration-backed JSON must be strictly parsed before this
        // snapshot leaves the verifier, even on a receipt-eligible fast read.
        // Subsequent validation/rendering obtains isolated deep copies.
        payloadJsonParses=snapshot.documents.parsedCount
        check(payloadJsonParses==jsonContents.size)
        finishPhase(3) // member closure, reads, hashes, JSON decoding and strict parsing
        if(!fast){runtime++;validator(snapshot)}
        return snapshot
        }finally{
            finishPhase(4)
            metrics(ThemeVerificationMetrics(path,ecdsa,runtime,(System.nanoTime()-started)/1_000_000L,
                phaseNs[0]/1_000_000L,phaseNs[1]/1_000_000L,phaseNs[2]/1_000_000L,phaseNs[3]/1_000_000L,
                payloadJsonParses=payloadJsonParses,manifestJsonParses=manifestJsonParses))
        }
    }
}
