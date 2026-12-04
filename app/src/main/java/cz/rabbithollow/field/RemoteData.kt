package cz.rabbithollow.field

import cz.rabbithollow.field.core.Labels
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.net.URL
import java.io.ByteArrayOutputStream
import javax.net.ssl.HttpsURLConnection

class DataUnavailable(message: String,val httpStatus: Int?=null): Exception(message)

object RemoteData {
    /** Bez automatických přesměrování: bearer nesmí odtéct na jinou doménu. */
    private fun request(url: String,body: JSONObject?=null,token: String?=null): JSONObject {
        val uri=URI(url)
        require(uri.scheme=="https" && !uri.host.isNullOrEmpty() && uri.userInfo==null && uri.fragment==null) { "Je nutná HTTPS adresa bez přihlašovacích údajů v URL." }
        val c=URL(url).openConnection() as HttpsURLConnection
        c.connectTimeout=10000;c.readTimeout=15000;c.instanceFollowRedirects=false
        c.setRequestProperty("User-Agent","VeloScope/${BuildConfig.VERSION_NAME} (Android; github.com/patrikdjasnik-eng/cyber-security-phone-cam-)")
        c.setRequestProperty("Accept","application/json")
        if(!token.isNullOrBlank()) {
            require(!token.contains('\n') && !token.contains('\r'))
            c.setRequestProperty("Authorization","Bearer $token")
        }
        try {
            if(body!=null) {
                c.requestMethod="POST";c.doOutput=true;c.setRequestProperty("Content-Type","application/json; charset=utf-8")
                c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
            val status=c.responseCode
            if(status !in 200..299)throw DataUnavailable(when(status) {
                401,403->"Zdroj odmítl přístup. Ověř přihlášení a oprávnění."
                404->"Zdroj nebo záznam nebyl nalezen (HTTP 404)."
                429->"Zdroj omezuje počet požadavků. Zkus to později."
                in 300..399->"Zdroj požaduje přesměrování. Použij jeho konečnou HTTPS adresu."
                else->"Zdroj vrátil HTTP $status."
            },status)
            val bytes=c.inputStream.use { input ->
                val out=ByteArrayOutputStream();val buffer=ByteArray(8192)
                while(out.size()<=1_048_576) {
                    val count=input.read(buffer,0,minOf(buffer.size,1_048_577-out.size()))
                    if(count<0)break
                    out.write(buffer,0,count)
                }
                out.toByteArray()
            }
            if(bytes.size>1_048_576)throw DataUnavailable("Odpověď zdroje je příliš velká.")
            return JSONObject(bytes.toString(Charsets.UTF_8))
        } finally { c.disconnect() }
    }
    fun product(code: String): JSONObject? {
        require(code.length in setOf(8,12,13,14) && Labels.validCheckDigit(code)) { "Online katalog vyžaduje platný GTIN/EAN." }
        val root=try {request("https://world.openfoodfacts.org/api/v2/product/$code.json?fields=product_name,brands,manufacturing_places,quantity,last_modified_t")}
            catch(e: DataUnavailable){if(e.httpStatus==404)return null else throw e}
        if(root.optInt("status")==0)return null
        val p=root.optJSONObject("product") ?: throw DataUnavailable("Katalog vrátil neplatnou odpověď.")
        return JSONObject().put("name",p.optString("product_name")).put("brand",p.optString("brands"))
            .put("manufacturing_places",p.optString("manufacturing_places")).put("quantity",p.optString("quantity"))
            .put("source","https://world.openfoodfacts.org/product/$code").put("source_modified_unix",p.optLong("last_modified_t"))
    }
    fun prices(code: String): JSONObject {
        require(code.all { it in '0'..'9' } && code.length in setOf(8,12,13,14))
        val root=request("https://prices.openfoodfacts.org/api/v1/prices?product_code=$code&order_by=-date&size=10")
        val items=root.optJSONArray("items") ?: throw DataUnavailable("Ceník vrátil neplatnou odpověď.")
        val result=JSONArray()
        for(i in 0 until items.length()) {
            val p=items.getJSONObject(i)
            result.put(JSONObject().put("price",p.opt("price")).put("currency",p.optString("currency"))
                .put("date",p.optString("date")).put("per",p.optString("price_per"))
                .put("discount",p.optBoolean("price_is_discounted"))
                .put("location",p.optJSONObject("location")?.optString("osm_name").orEmpty())
                .put("source","https://prices.openfoodfacts.org/prices/${p.optInt("id")}"))
        }
        return JSONObject().put("observations",result).put("source","Open Prices (ODbL)")
    }
    fun vehicle(endpoint: String,token: String,identifier: String,reason: String): JSONObject {
        require(token.isNotBlank()) { "Chybí přístupový token." }
        require(reason.trim().length in 3..200) { "Vyplň účel dotazu (3–200 znaků)." }
        val value=identifier.trim().uppercase(java.util.Locale.ROOT)
        val vin=Labels.normalizeVin(value)
        require(vin!=null || Regex("[A-Z0-9 -]{3,12}").matches(value)) { "Zadej VIN (17 znaků) nebo SPZ." }
        val reply=request(endpoint,JSONObject().put("type",if(vin!=null)"vin" else "plate").put("identifier",vin ?: value)
            .put("reason",reason.trim()),token)
        require(reply.optString("status") in setOf("found","not_found")) { "Zdroj nedodržuje formát odpovědi konektoru." }
        require(reply.optString("source").isNotBlank()) { "Odpověď neobsahuje zdroj údajů." }
        if(reply.optString("status")=="found")require(reply.optJSONObject("vehicle")!=null) { "Chybí údaje o vozidle." }
        return reply
    }
}
