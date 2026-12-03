package cz.rabbithollow.field.core

import java.time.LocalDate

data class LabelField(val ai: String,val title: String,val value: String)
data class LabelInfo(val fields: List<LabelField>,val issues: List<String>,val gs1: Boolean)

object Labels {
    private data class Rule(val title: String,val length: Int,val numeric: Boolean=true)
    private val rules=mapOf(
        "00" to Rule("SSCC palety",18),"01" to Rule("GTIN zboží",14),"02" to Rule("GTIN obsahu",14),
        "10" to Rule("Šarže",-20,false),"11" to Rule("Datum výroby zboží (YYMMDD)",6),
        "13" to Rule("Datum balení (YYMMDD)",6),"15" to Rule("Minimální trvanlivost (YYMMDD)",6),
        "17" to Rule("Spotřebujte do (YYMMDD)",6),"21" to Rule("Sériové číslo",-20,false),
        "30" to Rule("Počet kusů",-8),"37" to Rule("Počet jednotek",-8),
        "240" to Rule("Kód výrobce",-30,false),"400" to Rule("Objednávka",-30,false),
        "410" to Rule("GLN příjemce",13),"411" to Rule("GLN fakturace",13),"412" to Rule("GLN dodavatele",13),
        "414" to Rule("GLN místa",13)
    )
    fun validCheckDigit(value: String): Boolean {
        if(value.length<2 || !value.all { it in '0'..'9' })return false
        val sum=value.dropLast(1).reversed().mapIndexed { i,c->(c-'0')*if(i%2==0)3 else 1 }.sum()
        return (10-sum%10)%10==value.last()-'0'
    }
    fun parse(raw: String): LabelInfo {
        if(raw.length>4096)return LabelInfo(emptyList(),listOf("Obsah je příliš dlouhý pro rozbor."),false)
        val marked=raw.startsWith("]C1") || raw.startsWith("]d2") || raw.startsWith("]Q3")
        var text=if(marked)raw.drop(3) else raw
        val hri=text.startsWith("(")
        // Čistě numerický Code 128 nepovažujeme automaticky za GS1.
        if(!marked && !hri && '\u001d' !in text)return LabelInfo(emptyList(),emptyList(),false)
        val fields=mutableListOf<LabelField>();val issues=mutableListOf<String>()
        while(text.isNotEmpty()) {
            text=text.trimStart('\u001d')
            if(text.isEmpty())break
            val ai=if(hri) Regex("^\\((\\d{2,4})\\)").find(text)?.groupValues?.get(1) else rules.keys.sortedByDescending { it.length }.firstOrNull { text.startsWith(it) }
            val rule=rules[ai]
            if(ai==null || rule==null) {issues.add("Neznámý nebo poškozený AI; zbytek nebyl odhadován.");break}
            text=text.drop(ai.length+if(hri)2 else 0)
            val delimiter=if(hri)text.indexOf('(') else text.indexOf('\u001d')
            val size=if(rule.length>0)rule.length else if(delimiter>=0)delimiter else text.length
            if(size>text.length || size==0 || size>kotlin.math.abs(rule.length)) {issues.add("Neplatná délka AI $ai.");break}
            val value=text.take(size);text=text.drop(size)
            if(rule.numeric && !value.all { it in '0'..'9' })issues.add("AI $ai má obsahovat číslice.")
            if(ai in setOf("00","01","02","410","411","412","414") && !validCheckDigit(value))issues.add("AI $ai: nesouhlasí kontrolní číslice.")
            if(ai in setOf("11","13","15","17") && value.all { it in '0'..'9' }) {
                try { LocalDate.of(2000+value.take(2).toInt(),value.substring(2,4).toInt(),value.takeLast(2).toInt().coerceAtLeast(1)) }
                catch(_:Exception){issues.add("AI $ai obsahuje neplatné datum.")}
            }
            fields.add(LabelField(ai,rule.title,value))
        }
        return LabelInfo(fields,issues,true)
    }
    fun normalizeVin(value: String): String? = value.trim().uppercase(java.util.Locale.ROOT).takeIf { Regex("[A-HJ-NPR-Z0-9]{17}").matches(it) }
    fun gtinFromScan(raw: String,format: String): String? {
        val gs1=parse(raw).fields.firstOrNull { it.ai in setOf("01","02") && validCheckDigit(it.value) }?.value
        if(gs1!=null)return gs1
        if(format=="UPC-E" && raw.length==8 && raw.all { it in '0'..'9' } && raw[0] in "01") {
            val n=raw[0];val a=raw.substring(1,7);val check=raw.last()
            val upca=when(a[5]) {
                '0','1','2'->"$n${a.take(2)}${a[5]}0000${a.substring(2,5)}$check"
                '3'->"$n${a.take(3)}00000${a.substring(3,5)}$check"
                '4'->"$n${a.take(4)}00000${a[4]}$check"
                else->"$n${a.take(5)}0000${a[5]}$check"
            }
            return upca.takeIf { validCheckDigit(it) }
        }
        return raw.takeIf { format in setOf("EAN-13","EAN-8","UPC-A") && it.length in setOf(8,12,13,14) && validCheckDigit(it) }
    }
    fun csv(vararg cells: Any?): String = cells.joinToString(",") {
        var s=it?.toString().orEmpty()
        if(s.trimStart().firstOrNull() in listOf('=','+','-','@','\t','\r'))s="'$s"
        "\"${s.replace("\"","\"\"")}\""
    }
}
