package cz.rabbithollow.field.core

import java.util.Locale

object MotionClasses {
    val supported=setOf("person","bicycle","car","motorcycle","bus","truck")
    fun normalized(label: String)=label.trim().lowercase(Locale.ROOT)
    fun accepts(label: String)=normalized(label) in supported
    fun family(label: String)=when(val name=normalized(label)){"car","truck","bus"->"road_vehicle";else->name}
    fun name(label: String)=when(normalized(label)) {
        "person"->"osoba";"bicycle"->"jízdní kolo";"car"->"osobní auto";"truck"->"nákladní auto";"bus"->"autobus";"motorcycle"->"motocykl";else->"objekt"
    }
}

enum class SpeedState(val short: String,val explanation: String) {
    NEEDS_SCALE("KALIBRACE","Nejdřív kalibruj skutečnou plochu v metrech."),
    OUTSIDE_AREA("MIMO PLOCHU","Spodní bod objektu musí být uvnitř kalibrované plochy."),
    COLLECTING("SBÍRÁM VZORKY","Sbírám platné polohy a časový úsek; potřebný počet je uveden u stopy."),
    AMBIGUOUS("NEJASNÁ STOPA","Objekty se překrývají; rychlost mezi nimi nepřenáším."),
    UNSTABLE("NESTABILNÍ","Poloha objektu kolísá; výpočet zatím není spolehlivý."),
    MEASURED("KM/H","Rychlost vypočtena z kalibrovaných poloh a časů.")
}
