package cz.rabbithollow.field

import cz.rabbithollow.field.core.Labels
import java.time.Duration
import java.time.Instant
import java.util.Locale
import org.json.JSONObject

/** Maps data for the exact GTIN into the existing offline product cache. */
internal object FoodProduct {
    const val fields = "code,product_name,product_name_cs,brands,manufacturing_places,quantity,last_modified_t," +
        "ingredients_text,ingredients_text_cs,ingredients_lc,product_quantity_unit,nutrition_data_per,no_nutrition_data,nutriments"

    private val gtinLengths = setOf(8, 12, 13, 14)
    private fun canonical(code: String): String? =
        code.takeIf { it.length in gtinLengths && Labels.validCheckDigit(it) }?.padStart(14, '0')

    fun validCode(code: String) = canonical(code) != null

    /** Fetch age is independent of the catalog entry's last edit date. */
    fun hasFreshLookup(record: JSONObject?, now: Instant = Instant.now()): Boolean {
        if (record?.optBoolean("food_lookup_completed") != true) return false
        val cached = record.string("cached_at")?.let { runCatching { Instant.parse(it) }.getOrNull() }
            ?: return false
        val age = Duration.between(cached, now)
        return !age.isNegative && age < Duration.ofDays(7)
    }

    fun parse(requested: String, root: JSONObject): JSONObject? {
        val expected = requireNotNull(canonical(requested)) { "Online katalog vyžaduje platný GTIN/EAN." }
        val state = root.optInt("status", -1)
        if (state == 0) return null
        val product = root.optJSONObject("product")?.takeIf { state == 1 }
            ?: throw DataUnavailable("Katalog vrátil neplatnou odpověď.")
        // A top-level code may simply be an echo of the GET path. Product identity must
        // also be stated on the record itself before we claim an exact match.
        val actual = product.string("code")
        val responseCode = root.string("code")
        if (actual == null || canonical(actual) != expected ||
            (root.has("code") && (responseCode == null || canonical(responseCode) != expected))) {
            throw DataUnavailable("Kód v odpovědi nesouhlasí s naskenovaným zbožím.")
        }
        val record = JSONObject()
            .put("name", product.string("product_name_cs") ?: product.string("product_name"))
            .put("brand", product.string("brands"))
            .put("manufacturing_places", product.string("manufacturing_places"))
            .put("quantity", product.string("quantity"))
            .put("source", "https://world.openfoodfacts.org/product/$actual")
        product.optLong("last_modified_t").takeIf { it > 0 }?.let { record.put("source_modified_unix", it) }
        val czech = product.string("ingredients_text_cs")
        (czech ?: product.string("ingredients_text"))?.let { ingredients ->
            record.put("ingredients", ingredients)
            val language = if (czech != null) "cs" else product.string("ingredients_lc")
            language?.let { record.put("ingredients_language", it) }
        }
        val values = product.optJSONObject("nutriments")
        if (values != null && !product.optString("no_nutrition_data").equals("on", ignoreCase = true)) {
            val nutrition = JSONObject()
            val modifiers = JSONObject()
            fun copyNutrient(name: String, entry: String) {
                val value = values.nonNegative("${name}_100g") ?: return
                val rawModifier = values.string("${name}_modifier")
                val modifier = when (rawModifier) {
                    null, "=" -> null
                    "<", ">", "≤", "≥", "~" -> rawModifier
                    "<=" -> "≤"
                    ">=" -> "≥"
                    else -> return // including "-", meaning not specified on packaging
                }
                nutrition.put(entry, value)
                modifier?.let { modifiers.put(entry, it) }
            }
            // OFF’s *_100g keys represent standard units for the product as sold, never a portion.
            listOf(
                "energy-kcal" to "energy_kcal",
                "energy-kj" to "energy_kj",
                "fat" to "fat_g",
                "saturated-fat" to "saturated_fat_g",
                "carbohydrates" to "carbohydrates_g",
                "sugars" to "sugars_g",
                "proteins" to "protein_g",
                "fiber" to "fiber_g",
                "salt" to "salt_g",
            ).forEach { (name, entry) -> copyNutrient(name, entry) }
            if (!values.has("energy-kj_100g") && !values.has("energy-kj_modifier")) {
                copyNutrient("energy", "energy_kj")
            }
            if (nutrition.length() > 0) {
                record.put("nutrition_basis", nutritionBasis(product))
                record.put("nutrition", nutrition)
                if (modifiers.length() > 0) record.put("nutrition_modifiers", modifiers)
            }
        }
        return record
    }

    private fun nutritionBasis(product: JSONObject): String {
        val declared = product.optString("nutrition_data_per").lowercase(Locale.ROOT).replace(" ", "")
        if (declared == "100ml") return "100 ml"
        // OFF uses the spelling '100g' for both weights and liquids. Do not silently label an
        // unidentified denominator as grams or infer a volume conversion from package size.
        val massUnit = product.string("product_quantity_unit")?.lowercase(Locale.ROOT)
            ?: product.string("quantity")?.let {
                Regex("""^\s*\d+(?:[.,]\d+)?\s*(mg|g|kg)\s*$""", RegexOption.IGNORE_CASE)
                    .matchEntire(it)?.groupValues?.get(1)?.lowercase(Locale.ROOT)
            }
        return if (declared == "100g" && massUnit in setOf("g", "mg", "kg")) "100 g" else "100 g / 100 ml"
    }

    private fun JSONObject.string(key: String) =
        (opt(key) as? String)?.trim()?.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }

    private fun JSONObject.nonNegative(key: String): Double? {
        val number = when (val value = opt(key)) {
            is Number -> value.toDouble()
            is String -> value.trim().toDoubleOrNull()
            else -> null
        }
        return number?.takeIf { it.isFinite() && it >= 0.0 }
    }
}
