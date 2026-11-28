package app.ninjavpn.android.model

/**
 * One selectable entry in the server list. [premium] is kept purely for the badge:
 * the patched build never blocks a premium entry, it always connects.
 */
data class Server(
    val id: String,
    val city: String,
    val country: String,
    val flag: String,
    val premium: Boolean,
    val region: String
) {
    val display: String get() = "$flag $city, $country"
}

object ServerCatalog {

    const val SMART_ID = "smart-fastest"

    val smart: Server = Server(
        id = SMART_ID,
        city = "Smart location",
        country = "Fastest available",
        flag = "\u26A1",
        premium = false,
        region = "Fastest"
    )

    /** Region order used by the list screen. */
    val regions = listOf("Americas", "Europe", "Middle East & Africa", "Asia Pacific")

    val servers: List<Server> = buildList {
        // Americas
        add(Server("us-newyork-01", "New York", "United States", "\uD83C\uDDFA\uD83C\uDDF8", true, "Americas"))
        add(Server("us-losangeles-02", "Los Angeles", "United States", "\uD83C\uDDFA\uD83C\uDDF8", true, "Americas"))
        add(Server("us-chicago-03", "Chicago", "United States", "\uD83C\uDDFA\uD83C\uDDF8", true, "Americas"))
        add(Server("us-miami-04", "Miami", "United States", "\uD83C\uDDFA\uD83C\uDDF8", false, "Americas"))
        add(Server("us-dallas-05", "Dallas", "United States", "\uD83C\uDDFA\uD83C\uDDF8", true, "Americas"))
        add(Server("us-seattle-06", "Seattle", "United States", "\uD83C\uDDFA\uD83C\uDDF8", true, "Americas"))
        add(Server("ca-toronto-01", "Toronto", "Canada", "\uD83C\uDDE8\uD83C\uDDE6", true, "Americas"))
        add(Server("ca-vancouver-02", "Vancouver", "Canada", "\uD83C\uDDE8\uD83C\uDDE6", false, "Americas"))
        add(Server("mx-mexico-01", "Mexico City", "Mexico", "\uD83C\uDDF2\uD83C\uDDFD", true, "Americas"))
        add(Server("br-saopaulo-01", "São Paulo", "Brazil", "\uD83C\uDDE7\uD83C\uDDF7", true, "Americas"))
        add(Server("ar-buenosaires-01", "Buenos Aires", "Argentina", "\uD83C\uDDE6\uD83C\uDDF7", true, "Americas"))
        add(Server("cl-santiago-01", "Santiago", "Chile", "\uD83C\uDDE8\uD83C\uDDF1", true, "Americas"))
        add(Server("co-bogota-01", "Bogotá", "Colombia", "\uD83C\uDDE8\uD83C\uDDF4", false, "Americas"))

        // Europe
        add(Server("gb-london-01", "London", "United Kingdom", "\uD83C\uDDEC\uD83C\uDDE7", true, "Europe"))
        add(Server("gb-manchester-02", "Manchester", "United Kingdom", "\uD83C\uDDEC\uD83C\uDDE7", false, "Europe"))
        add(Server("de-frankfurt-01", "Frankfurt", "Germany", "\uD83C\uDDE9\uD83C\uDDEA", true, "Europe"))
        add(Server("de-berlin-02", "Berlin", "Germany", "\uD83C\uDDE9\uD83C\uDDEA", true, "Europe"))
        add(Server("fr-paris-01", "Paris", "France", "\uD83C\uDDEB\uD83C\uDDF7", true, "Europe"))
        add(Server("nl-amsterdam-01", "Amsterdam", "Netherlands", "\uD83C\uDDF3\uD83C\uDDF1", true, "Europe"))
        add(Server("ch-zurich-01", "Zürich", "Switzerland", "\uD83C\uDDE8\uD83C\uDDED", true, "Europe"))
        add(Server("at-vienna-01", "Vienna", "Austria", "\uD83C\uDDE6\uD83C\uDDF9", true, "Europe"))
        add(Server("se-stockholm-01", "Stockholm", "Sweden", "\uD83C\uDDF8\uD83C\uDDEA", true, "Europe"))
        add(Server("no-oslo-01", "Oslo", "Norway", "\uD83C\uDDF3\uD83C\uDDF4", true, "Europe"))
        add(Server("dk-copenhagen-01", "Copenhagen", "Denmark", "\uD83C\uDDE9\uD83C\uDDF0", true, "Europe"))
        add(Server("fi-helsinki-01", "Helsinki", "Finland", "\uD83C\uDDEB\uD83C\uDDEE", true, "Europe"))
        add(Server("pl-warsaw-01", "Warsaw", "Poland", "\uD83C\uDDF5\uD83C\uDDF1", false, "Europe"))
        add(Server("cz-prague-01", "Prague", "Czechia", "\uD83C\uDDE8\uD83C\uDDFF", true, "Europe"))
        add(Server("es-madrid-01", "Madrid", "Spain", "\uD83C\uDDEA\uD83C\uDDF8", true, "Europe"))
        add(Server("it-milan-01", "Milan", "Italy", "\uD83C\uDDEE\uD83C\uDDF9", true, "Europe"))
        add(Server("pt-lisbon-01", "Lisbon", "Portugal", "\uD83C\uDDF5\uD83C\uDDF9", false, "Europe"))
        add(Server("ie-dublin-01", "Dublin", "Ireland", "\uD83C\uDDEE\uD83C\uDDEA", true, "Europe"))
        add(Server("ro-bucharest-01", "Bucharest", "Romania", "\uD83C\uDDF7\uD83C\uDDF4", true, "Europe"))
        add(Server("ua-kyiv-01", "Kyiv", "Ukraine", "\uD83C\uDDFA\uD83C\uDDE6", true, "Europe"))
        add(Server("tr-istanbul-01", "Istanbul", "Türkiye", "\uD83C\uDDF9\uD83C\uDDF7", true, "Europe"))

        // Middle East & Africa
        add(Server("ae-dubai-01", "Dubai", "United Arab Emirates", "\uD83C\uDDE6\uD83C\uDDEA", true, "Middle East & Africa"))
        add(Server("sa-riyadh-01", "Riyadh", "Saudi Arabia", "\uD83C\uDDF8\uD83C\uDDE6", true, "Middle East & Africa"))
        add(Server("il-telaviv-01", "Tel Aviv", "Israel", "\uD83C\uDDEE\uD83C\uDDF1", true, "Middle East & Africa"))
        add(Server("qa-doha-01", "Doha", "Qatar", "\uD83C\uDDF6\uD83C\uDDE6", true, "Middle East & Africa"))
        add(Server("za-johannesburg-01", "Johannesburg", "South Africa", "\uD83C\uDDFF\uD83C\uDDE6", true, "Middle East & Africa"))
        add(Server("eg-cairo-01", "Cairo", "Egypt", "\uD83C\uDDEA\uD83C\uDDEC", false, "Middle East & Africa"))
        add(Server("ng-lagos-01", "Lagos", "Nigeria", "\uD83C\uDDF3\uD83C\uDDEC", true, "Middle East & Africa"))
        add(Server("ke-nairobi-01", "Nairobi", "Kenya", "\uD83C\uDDF0\uD83C\uDDEA", true, "Middle East & Africa"))

        // Asia Pacific
        add(Server("in-mumbai-01", "Mumbai", "India", "\uD83C\uDDEE\uD83C\uDDF3", false, "Asia Pacific"))
        add(Server("in-bengaluru-02", "Bengaluru", "India", "\uD83C\uDDEE\uD83C\uDDF3", true, "Asia Pacific"))
        add(Server("sg-singapore-01", "Singapore", "Singapore", "\uD83C\uDDF8\uD83C\uDDEC", true, "Asia Pacific"))
        add(Server("jp-tokyo-01", "Tokyo", "Japan", "\uD83C\uDDEF\uD83C\uDDF5", true, "Asia Pacific"))
        add(Server("jp-osaka-02", "Osaka", "Japan", "\uD83C\uDDEF\uD83C\uDDF5", true, "Asia Pacific"))
        add(Server("kr-seoul-01", "Seoul", "South Korea", "\uD83C\uDDF0\uD83C\uDDF7", true, "Asia Pacific"))
        add(Server("hk-hongkong-01", "Hong Kong", "Hong Kong", "\uD83C\uDDED\uD83C\uDDF0", true, "Asia Pacific"))
        add(Server("tw-taipei-01", "Taipei", "Taiwan", "\uD83C\uDDF9\uD83C\uDDFC", true, "Asia Pacific"))
        add(Server("au-sydney-01", "Sydney", "Australia", "\uD83C\uDDE6\uD83C\uDDFA", true, "Asia Pacific"))
        add(Server("au-melbourne-02", "Melbourne", "Australia", "\uD83C\uDDE6\uD83C\uDDFA", false, "Asia Pacific"))
        add(Server("nz-auckland-01", "Auckland", "New Zealand", "\uD83C\uDDF3\uD83C\uDDFF", true, "Asia Pacific"))
        add(Server("id-jakarta-01", "Jakarta", "Indonesia", "\uD83C\uDDEE\uD83C\uDDE9", true, "Asia Pacific"))
        add(Server("my-kualalumpur-01", "Kuala Lumpur", "Malaysia", "\uD83C\uDDF2\uD83C\uDDFE", true, "Asia Pacific"))
        add(Server("th-bangkok-01", "Bangkok", "Thailand", "\uD83C\uDDF9\uD83C\uDDED", true, "Asia Pacific"))
        add(Server("vn-hanoi-01", "Hanoi", "Vietnam", "\uD83C\uDDFB\uD83C\uDDF3", true, "Asia Pacific"))
        add(Server("ph-manila-01", "Manila", "Philippines", "\uD83C\uDDF5\uD83C\uDDED", true, "Asia Pacific"))
    }

    val default: Server get() = servers.first()

    fun byId(id: String?): Server? = when {
        id == null -> null
        id == SMART_ID -> smart
        else -> servers.firstOrNull { it.id == id }
    }

    fun all(): List<Server> = listOf(smart) + servers
}
