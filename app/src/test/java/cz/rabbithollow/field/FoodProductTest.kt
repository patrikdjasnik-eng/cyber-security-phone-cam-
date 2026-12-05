package cz.rabbithollow.field

import java.time.Instant
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FoodProductTest {
    private val ean = "5901234123457"
    private fun product(body: JSONObject, code: String = ean): JSONObject =
        JSONObject().put("status", 1).put("code", code).put("product", body.put("code", code))

    @Test fun prefersCzechAndReadsOnlyNormalizedValuesIncludingZero() {
        val data = JSONObject("""
            {"product_name":"Ham","product_name_cs":"Testovací šunka","brands":"Test",
            "ingredients_text":"pork, salt","ingredients_text_cs":"vepřové maso, sůl","quantity":"150 g",
            "nutrition_data_per":"100g","nutriments":{
                "energy-kcal_100g":102,"energy-kj_100g":429,"fat_100g":1.5,"saturated-fat_100g":0.5,
                "carbohydrates_100g":"0.4","sugars_100g":0,"proteins_100g":19,"fiber_100g":null,
                "salt_100g":1.7,"fiber_serving":5}}
        """)
        val result = requireNotNull(FoodProduct.parse(ean, product(data)))
        val nutrition = result.getJSONObject("nutrition")
        assertEquals("Testovací šunka", result.getString("name"))
        assertEquals("vepřové maso, sůl", result.getString("ingredients"))
        assertEquals("cs", result.getString("ingredients_language"))
        assertEquals("150 g", result.getString("quantity"))
        assertEquals("100 g", result.getString("nutrition_basis"))
        assertEquals(102.0, nutrition.getDouble("energy_kcal"), 0.0)
        assertEquals(429.0, nutrition.getDouble("energy_kj"), 0.0)
        assertEquals(19.0, nutrition.getDouble("protein_g"), 0.0)
        assertEquals(0.0, nutrition.getDouble("sugars_g"), 0.0)
        assertFalse(nutrition.has("fiber_g"))
        assertEquals("https://world.openfoodfacts.org/product/$ean", result.getString("source"))
    }

    @Test fun leavesMissingAndBadDataUnknownAndAllowsOtherLanguage() {
        val result = requireNotNull(FoodProduct.parse(ean, product(JSONObject("""
            {"product_name":"Food","ingredients_text":"Test","ingredients_lc":"en",
            "quantity":"Mixed package","nutriments":{"energy_100g":35,"fat_100g":-1,
            "sugars_100g":"NaN","proteins_100g":"","carbohydrates_100g":0,"salt_prepared_100g":1}}
        """))))
        val nutrition = result.getJSONObject("nutrition")
        assertEquals("en", result.getString("ingredients_language"))
        assertEquals("100 g / 100 ml", result.getString("nutrition_basis"))
        assertEquals(35.0, nutrition.getDouble("energy_kj"), 0.0)
        assertEquals(0.0, nutrition.getDouble("carbohydrates_g"), 0.0)
        for (missing in listOf("energy_kcal", "fat_g", "sugars_g", "protein_g", "salt_g")) {
            assertFalse(missing, nutrition.has(missing))
        }
    }

    @Test fun refusesDifferentGtinAndAcceptsOnlyEquivalentZeroPadding() {
        val upc = "036000291452"
        val ean13 = "0036000291452"
        val input = product(JSONObject().put("product_name", "Test"), ean13)
        assertNotNull(FoodProduct.parse(upc, input))
        assertThrows(DataUnavailable::class.java) { FoodProduct.parse(ean, input) }
        input.put("code", ean)
        assertThrows(DataUnavailable::class.java) { FoodProduct.parse(ean, input) }
        assertNull(FoodProduct.parse(ean, JSONObject().put("status", 0)))
    }

    @Test fun neverInventsNutritionWhenFlaggedAbsentAndAcceptsExplicitVolume() {
        val flagged = JSONObject("""{"nutriments":{"sugars_100g":0},"no_nutrition_data":"on"}""")
        assertFalse(requireNotNull(FoodProduct.parse(ean, product(flagged))).has("nutrition"))
        val volume = JSONObject("""{"nutriments":{"sugars_100g":2},"nutrition_data_per":"100 ml"}""")
        assertEquals("100 ml", requireNotNull(FoodProduct.parse(ean, product(volume))).getString("nutrition_basis"))
    }
    @Test fun responseEchoIsNotEvidenceOfProductIdentity() {
        val echoed = JSONObject().put("status", 1).put("code", ean)
            .put("product", JSONObject().put("product_name", "Bez kódu"))
        assertThrows(DataUnavailable::class.java) { FoodProduct.parse(ean, echoed) }

        val validRecordMalformedEnvelope = product(JSONObject()).put("code", 7)
        assertThrows(DataUnavailable::class.java) { FoodProduct.parse(ean, validRecordMalformedEnvelope) }
    }

    @Test fun preservesLabelBoundsAndDoesNotSubstituteEstimatesForMissingData() {
        val result = requireNotNull(FoodProduct.parse(ean, product(JSONObject("""
            {"nutriments":{"salt_100g":0.2,"salt_modifier":"<","fiber_100g":0,"fiber_modifier":"~",
            "energy-kj_100g":24,"energy-kj_modifier":"-","energy_100g":24,
            "saturated-fat_100g":0.8,"saturated-fat_modifier":"<=","proteins_100g":0,"fat_100g":4,"fat_modifier":"?"},
            "nutriments_estimated":{"carbohydrates_100g":2}}
        """))))
        val data = result.getJSONObject("nutrition")
        val modifiers = result.getJSONObject("nutrition_modifiers")
        assertEquals(0.2, data.getDouble("salt_g"), 0.0)
        assertEquals("<", modifiers.getString("salt_g"))
        assertEquals("~", modifiers.getString("fiber_g"))
        assertEquals("≤", modifiers.getString("saturated_fat_g"))
        assertEquals(0.0, data.getDouble("protein_g"), 0.0)
        assertFalse(modifiers.has("protein_g"))
        assertFalse(data.has("energy_kj"))
        assertFalse(data.has("fat_g"))
        assertFalse(data.has("carbohydrates_g"))
    }

    @Test fun cacheExpiresAndNeverConfusesLastProductEditWithFetchTime() {
        val now = Instant.parse("2026-12-05T00:00:00Z")
        val record = JSONObject().put("food_lookup_completed", true).put("source_modified_unix", 123L)
        assertFalse(FoodProduct.hasFreshLookup(record, now))
        assertTrue(FoodProduct.hasFreshLookup(record.put("cached_at", "2026-12-04T00:00:00Z"), now))
        assertFalse(FoodProduct.hasFreshLookup(record.put("cached_at", "2026-11-28T00:00:00Z"), now))
        assertFalse(FoodProduct.hasFreshLookup(record.put("cached_at", "2026-12-06T00:00:00Z"), now))
        assertFalse(FoodProduct.hasFreshLookup(record.put("cached_at", "neplatný čas"), now))
    }

}
