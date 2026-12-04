package cz.rabbithollow.field.core

/** Obecné karty kategorií detektoru, nikoli domnělé určení konkrétního jedince. */
data class AnimalInfo(val label: String,val group: String,val diet: String,val description: String,val source: String) {
    val name get()=MotionClasses.name(label)
    val identification get()=if(label in setOf("dog","cat","horse","sheep","cow"))"Plemeno, věk a pohlaví neurčeny."else "Konkrétní druh, věk a pohlaví neurčeny."
}
object Animals {
    private const val adw="https://animaldiversity.org/accounts/"
    private const val zoo="https://animals.sandiegozoo.org/animals/"
    val entries=listOf(
        AnimalInfo("bird","Ptáci","Liší se podle druhu.","Opeření obratlovci. Ne všichni ptáci létají; tento model nerozlišuje holuba, vrabce ani jiné druhy.",zoo+"birds"),
        AnimalInfo("cat","Savci · kočkovití","Masožravec.","Kategorie kočka. Obecné informace se vztahují ke kočce domácí; nejde o určení plemene.",adw+"Felis_catus/"),
        AnimalInfo("dog","Savci · psovití","Pestrá potrava; potřeby závisí na věku a velikosti.","Kategorie pes. Velikost, vzhled i způsob pohybu se mezi plemeny značně liší.",adw+"Canis_lupus_familiaris/"),
        AnimalInfo("horse","Savci · koňovití","Býložravec, zejména trávy.","Kategorie kůň. Obecná karta nepřiřazuje konkrétní plemeno ani využití zvířete.",adw+"Equus_caballus/"),
        AnimalInfo("sheep","Savci · turovití","Býložravec, zejména trávy.","Kategorie ovce. Ovce patří mezi přežvýkavce; plemeno ani pohlaví se ze štítku modelu nepozná.",adw+"Ovis_aries/"),
        AnimalInfo("cow","Savci · turovití","Býložravec, trávy a další rostliny.","Kategorie skot. Anglické označení modelu cow zde nepotvrzuje, že jde o samici. Skot patří mezi přežvýkavce.",adw+"Bos_taurus/"),
        AnimalInfo("elephant","Savci · slonovití","Rostliny, listí, trávy, plody a kůra.","Kategorie slon zahrnuje více druhů. Obecná karta nerozlišuje africké a asijské slony.",zoo+"elephant"),
        AnimalInfo("bear","Savci · medvědovití","Liší se podle druhu; u mnoha druhů všežravá.","Kategorie medvěd zahrnuje více druhů s rozdílným prostředím i potravou.",adw+"Ursidae/"),
        AnimalInfo("zebra","Savci · koňovití","Býložravec.","Kategorie zebra zahrnuje více druhů afrických koňovitých. Konkrétní druh z této detekce není potvrzen.",zoo+"zebra"),
        AnimalInfo("giraffe","Savci · žirafovití","Býložravec, zejména listy stromů.","Kategorie žirafa. Dlouhý krk a jazyk umožňují získávat listy z větví.",zoo+"giraffe")
    )
    fun find(label: String)=entries.firstOrNull {it.label==MotionClasses.normalized(label)}
}
