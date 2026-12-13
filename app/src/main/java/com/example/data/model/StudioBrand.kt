package com.example.data.model

import androidx.annotation.DrawableRes
import com.example.R

enum class StudioBrandKind {
    NETWORK,
    COMPANY
}

data class StudioSeedTitle(
    val imdbId: String,
    val title: String,
    val mediaType: MediaType,
    val year: String = ""
) {
    fun toMediaItem(brandName: String): MediaItem = MediaItem(
        id = imdbId,
        imdbId = imdbId,
        title = title,
        type = mediaType,
        provider = brandName,
        posterUrl = "https://images.metahub.space/poster/medium/$imdbId/img",
        landscapeUrl = "https://images.metahub.space/background/medium/$imdbId/img",
        backgroundUrl = "https://images.metahub.space/background/medium/$imdbId/img",
        category = if (mediaType == MediaType.TV_SHOW) "TV Series · $brandName" else brandName,
        year = year,
        badgeLabel = brandName
    )
}

data class StudioBrand(
    val id: String,
    val name: String,
    val kind: StudioBrandKind,
    @DrawableRes val logoRes: Int,
    val streamingCatalogId: String? = null,
    val wikidataQIds: List<String> = emptyList(),
    val matchTerms: List<String> = emptyList(),
    val curatedCatalog: List<StudioSeedTitle> = emptyList()
)

object StudioBrandsCatalog {
    const val STREAMING_CATALOGS_MANIFEST_URL =
        "https://7a82163c306e-stremio-netflix-catalog-addon.baby-beamup.club/bmZ4LGFtcCxkbnAsaGJtLGF0cCxwbXAsaGx1OjoxNzQ5OTA0MDAwMDAw/manifest.json"

    const val CINEMETA_MANIFEST_URL = "https://v3-cinemeta.strem.io/manifest.json"

    private val netflixCurated = listOf(
        StudioSeedTitle("tt1302006", "The Irishman", MediaType.MOVIE, "2019"),
        StudioSeedTitle("tt11564570", "Glass Onion", MediaType.MOVIE, "2022"),
        StudioSeedTitle("tt6155172", "Roma", MediaType.MOVIE, "2018"),
        StudioSeedTitle("tt8936646", "Extraction", MediaType.MOVIE, "2020"),
        StudioSeedTitle("tt12263384", "Extraction II", MediaType.MOVIE, "2023"),
        StudioSeedTitle("tt1016150", "All Quiet on the Western Front", MediaType.MOVIE, "2022"),
        StudioSeedTitle("tt11301886", "Rebel Ridge", MediaType.MOVIE, "2024"),
        StudioSeedTitle("tt11286314", "Don't Look Up", MediaType.MOVIE, "2021"),
        StudioSeedTitle("tt7991608", "Red Notice", MediaType.MOVIE, "2021"),
        StudioSeedTitle("tt2737304", "Bird Box", MediaType.MOVIE, "2018"),
        StudioSeedTitle("tt2463208", "The Adam Project", MediaType.MOVIE, "2022"),
        StudioSeedTitle("tt7653254", "Marriage Story", MediaType.MOVIE, "2019"),
        StudioSeedTitle("tt1488589", "Guillermo del Toro's Pinocchio", MediaType.MOVIE, "2022"),
        StudioSeedTitle("tt7846844", "Enola Holmes", MediaType.MOVIE, "2020"),
        StudioSeedTitle("tt21382296", "Carry-On", MediaType.MOVIE, "2024"),
        StudioSeedTitle("tt20215968", "Hit Man", MediaType.MOVIE, "2023"),
        StudioSeedTitle("tt4574334", "Stranger Things", MediaType.TV_SHOW, "2016"),
        StudioSeedTitle("tt10919420", "Squid Game", MediaType.TV_SHOW, "2021"),
        StudioSeedTitle("tt13443470", "Wednesday", MediaType.TV_SHOW, "2022"),
        StudioSeedTitle("tt5753856", "Dark", MediaType.TV_SHOW, "2017"),
        StudioSeedTitle("tt14403178", "Beef", MediaType.TV_SHOW, "2023"),
        StudioSeedTitle("tt13918776", "The Night Agent", MediaType.TV_SHOW, "2023"),
        StudioSeedTitle("tt11737520", "One Piece", MediaType.TV_SHOW, "2023"),
        StudioSeedTitle("tt6468322", "Money Heist", MediaType.TV_SHOW, "2017"),
        StudioSeedTitle("tt4786824", "The Crown", MediaType.TV_SHOW, "2016"),
        StudioSeedTitle("tt5071412", "Ozark", MediaType.TV_SHOW, "2017")
    )

    private val appleTvCurated = listOf(
        StudioSeedTitle("tt10366460", "CODA", MediaType.MOVIE, "2021"),
        StudioSeedTitle("tt5537002", "Killers of the Flower Moon", MediaType.MOVIE, "2023"),
        StudioSeedTitle("tt14257582", "Wolfs", MediaType.MOVIE, "2024"),
        StudioSeedTitle("tt16311594", "F1: The Movie", MediaType.MOVIE, "2025"),
        StudioSeedTitle("tt13287846", "Napoleon", MediaType.MOVIE, "2023"),
        StudioSeedTitle("tt15326988", "Ghosted", MediaType.MOVIE, "2023"),
        StudioSeedTitle("tt24169886", "The Instigators", MediaType.MOVIE, "2024"),
        StudioSeedTitle("tt10999120", "Spirited", MediaType.MOVIE, "2022"),
        StudioSeedTitle("tt12758060", "Tetris", MediaType.MOVIE, "2023"),
        StudioSeedTitle("tt6048922", "Greyhound", MediaType.MOVIE, "2020"),
        StudioSeedTitle("tt6857376", "Palmer", MediaType.MOVIE, "2021"),
        StudioSeedTitle("tt3420504", "Finch", MediaType.MOVIE, "2021"),
        StudioSeedTitle("tt1896747", "Fly Me to the Moon", MediaType.MOVIE, "2024"),
        StudioSeedTitle("tt15009428", "Argylle", MediaType.MOVIE, "2024"),
        StudioSeedTitle("tt13654226", "The Gorge", MediaType.MOVIE, "2025"),
        StudioSeedTitle("tt16431870", "The Family Plan", MediaType.MOVIE, "2023"),
        StudioSeedTitle("tt15939198", "Blitz", MediaType.MOVIE, "2024"),
        StudioSeedTitle("tt13207508", "Swan Song", MediaType.MOVIE, "2021"),
        StudioSeedTitle("tt11280740", "Severance", MediaType.TV_SHOW, "2022"),
        StudioSeedTitle("tt10986410", "Ted Lasso", MediaType.TV_SHOW, "2020"),
        StudioSeedTitle("tt14688458", "Silo", MediaType.TV_SHOW, "2023"),
        StudioSeedTitle("tt5875444", "Slow Horses", MediaType.TV_SHOW, "2022"),
        StudioSeedTitle("tt0804484", "Foundation", MediaType.TV_SHOW, "2021"),
        StudioSeedTitle("tt7772588", "For All Mankind", MediaType.TV_SHOW, "2019"),
        StudioSeedTitle("tt7203552", "The Morning Show", MediaType.TV_SHOW, "2019"),
        StudioSeedTitle("tt15677150", "Shrinking", MediaType.TV_SHOW, "2023"),
        StudioSeedTitle("tt2640044", "Masters of the Air", MediaType.TV_SHOW, "2024"),
        StudioSeedTitle("tt17677860", "Presumed Innocent", MediaType.TV_SHOW, "2024")
    )

    private val primeVideoCurated = listOf(
        StudioSeedTitle("tt3359350", "Road House", MediaType.MOVIE, "2024"),
        StudioSeedTitle("tt9466114", "The Idea of You", MediaType.MOVIE, "2024"),
        StudioSeedTitle("tt17351924", "Saltburn", MediaType.MOVIE, "2023"),
        StudioSeedTitle("tt16419074", "Air", MediaType.MOVIE, "2023"),
        StudioSeedTitle("tt9777666", "The Tomorrow War", MediaType.MOVIE, "2021"),
        StudioSeedTitle("tt14948432", "Red One", MediaType.MOVIE, "2024"),
        StudioSeedTitle("tt5363618", "Sound of Metal", MediaType.MOVIE, "2019"),
        StudioSeedTitle("tt4034228", "Manchester by the Sea", MediaType.MOVIE, "2016"),
        StudioSeedTitle("tt12262116", "Thirteen Lives", MediaType.MOVIE, "2022"),
        StudioSeedTitle("tt5462602", "The Big Sick", MediaType.MOVIE, "2017"),
        StudioSeedTitle("tt6802400", "Coming 2 America", MediaType.MOVIE, "2021"),
        StudioSeedTitle("tt0499097", "Without Remorse", MediaType.MOVIE, "2021"),
        StudioSeedTitle("tt23561236", "American Fiction", MediaType.MOVIE, "2023"),
        StudioSeedTitle("tt16426418", "Challengers", MediaType.MOVIE, "2024"),
        StudioSeedTitle("tt14858658", "Blink Twice", MediaType.MOVIE, "2024"),
        StudioSeedTitle("tt15314262", "The Beekeeper", MediaType.MOVIE, "2024"),
        StudioSeedTitle("tt1190634", "The Boys", MediaType.TV_SHOW, "2019"),
        StudioSeedTitle("tt12637874", "Fallout", MediaType.TV_SHOW, "2024"),
        StudioSeedTitle("tt7631058", "The Lord of the Rings: The Rings of Power", MediaType.TV_SHOW, "2022"),
        StudioSeedTitle("tt9288030", "Reacher", MediaType.TV_SHOW, "2022"),
        StudioSeedTitle("tt6741278", "Invincible", MediaType.TV_SHOW, "2021"),
        StudioSeedTitle("tt5687612", "Fleabag", MediaType.TV_SHOW, "2016"),
        StudioSeedTitle("tt11743610", "The Terminal List", MediaType.TV_SHOW, "2022"),
        StudioSeedTitle("tt5057054", "Jack Ryan", MediaType.TV_SHOW, "2018"),
        StudioSeedTitle("tt5788792", "The Marvelous Mrs. Maisel", MediaType.TV_SHOW, "2017")
    )

    private val huluCurated = listOf(
        StudioSeedTitle("tt11866324", "Prey", MediaType.MOVIE, "2022"),
        StudioSeedTitle("tt9484998", "Palm Springs", MediaType.MOVIE, "2020"),
        StudioSeedTitle("tt14509110", "No One Will Save You", MediaType.MOVIE, "2023"),
        StudioSeedTitle("tt13403046", "Fresh", MediaType.MOVIE, "2022"),
        StudioSeedTitle("tt13405810", "Quiz Lady", MediaType.MOVIE, "2023"),
        StudioSeedTitle("tt8633478", "Run", MediaType.MOVIE, "2020"),
        StudioSeedTitle("tt8522006", "Happiest Season", MediaType.MOVIE, "2020"),
        StudioSeedTitle("tt2560078", "Boston Strangler", MediaType.MOVIE, "2023"),
        StudioSeedTitle("tt15218000", "Fire Island", MediaType.MOVIE, "2022"),
        StudioSeedTitle("tt3427252", "The Boogeyman", MediaType.MOVIE, "2023"),
        StudioSeedTitle("tt14230458", "Poor Things", MediaType.MOVIE, "2023"),
        StudioSeedTitle("tt11813216", "The Banshees of Inisherin", MediaType.MOVIE, "2022"),
        StudioSeedTitle("tt9770150", "Nomadland", MediaType.MOVIE, "2020"),
        StudioSeedTitle("tt18412256", "Alien: Romulus", MediaType.MOVIE, "2024"),
        StudioSeedTitle("tt11563598", "A Complete Unknown", MediaType.MOVIE, "2024"),
        StudioSeedTitle("tt11389872", "Kingdom of the Planet of the Apes", MediaType.MOVIE, "2024"),
        StudioSeedTitle("tt14452776", "The Bear", MediaType.TV_SHOW, "2022"),
        StudioSeedTitle("tt2788316", "Shōgun", MediaType.TV_SHOW, "2024"),
        StudioSeedTitle("tt11691774", "Only Murders in the Building", MediaType.TV_SHOW, "2021"),
        StudioSeedTitle("tt5834204", "The Handmaid's Tale", MediaType.TV_SHOW, "2017"),
        StudioSeedTitle("tt7908628", "What We Do in the Shadows", MediaType.TV_SHOW, "2019"),
        StudioSeedTitle("tt2802850", "Fargo", MediaType.TV_SHOW, "2014"),
        StudioSeedTitle("tt9174558", "Dopesick", MediaType.TV_SHOW, "2021"),
        StudioSeedTitle("tt13623580", "Reservation Dogs", MediaType.TV_SHOW, "2021")
    )

    private val paramountPlusCurated = listOf(
        StudioSeedTitle("tt1745960", "Top Gun: Maverick", MediaType.MOVIE, "2022"),
        StudioSeedTitle("tt13433802", "A Quiet Place: Day One", MediaType.MOVIE, "2024"),
        StudioSeedTitle("tt9603212", "Mission: Impossible - Dead Reckoning Part One", MediaType.MOVIE, "2023"),
        StudioSeedTitle("tt2906216", "Dungeons & Dragons: Honor Among Thieves", MediaType.MOVIE, "2023"),
        StudioSeedTitle("tt5090568", "Transformers: Rise of the Beasts", MediaType.MOVIE, "2023"),
        StudioSeedTitle("tt12412888", "Sonic the Hedgehog 2", MediaType.MOVIE, "2022"),
        StudioSeedTitle("tt11152168", "IF", MediaType.MOVIE, "2024"),
        StudioSeedTitle("tt17663992", "Scream VI", MediaType.MOVIE, "2023"),
        StudioSeedTitle("tt15474916", "Smile", MediaType.MOVIE, "2022"),
        StudioSeedTitle("tt9218128", "Gladiator II", MediaType.MOVIE, "2024"),
        StudioSeedTitle("tt8332922", "A Quiet Place Part II", MediaType.MOVIE, "2020"),
        StudioSeedTitle("tt3794354", "Sonic the Hedgehog", MediaType.MOVIE, "2020"),
        StudioSeedTitle("tt18259086", "Sonic the Hedgehog 3", MediaType.MOVIE, "2024"),
        StudioSeedTitle("tt5537002", "Killers of the Flower Moon", MediaType.MOVIE, "2023"),
        StudioSeedTitle("tt10640346", "Babylon", MediaType.MOVIE, "2022"),
        StudioSeedTitle("tt13320622", "The Lost City", MediaType.MOVIE, "2022"),
        StudioSeedTitle("tt13991232", "1883", MediaType.TV_SHOW, "2021"),
        StudioSeedTitle("tt18335752", "1923", MediaType.TV_SHOW, "2022"),
        StudioSeedTitle("tt16358384", "Tulsa King", MediaType.TV_SHOW, "2022"),
        StudioSeedTitle("tt13111078", "Lioness", MediaType.TV_SHOW, "2023"),
        StudioSeedTitle("tt11712058", "Mayor of Kingstown", MediaType.TV_SHOW, "2021"),
        StudioSeedTitle("tt12327578", "Star Trek: Strange New Worlds", MediaType.TV_SHOW, "2022"),
        StudioSeedTitle("tt2934286", "Halo", MediaType.TV_SHOW, "2022"),
        StudioSeedTitle("tt11041332", "Yellowjackets", MediaType.TV_SHOW, "2021")
    )

    private val hboMaxCurated = listOf(
        StudioSeedTitle("tt15239678", "Dune: Part Two", MediaType.MOVIE, "2024"),
        StudioSeedTitle("tt1160419", "Dune", MediaType.MOVIE, "2021"),
        StudioSeedTitle("tt1877830", "The Batman", MediaType.MOVIE, "2022"),
        StudioSeedTitle("tt1517268", "Barbie", MediaType.MOVIE, "2023"),
        StudioSeedTitle("tt12361974", "Zack Snyder's Justice League", MediaType.MOVIE, "2021"),
        StudioSeedTitle("tt7286456", "Joker", MediaType.MOVIE, "2019"),
        StudioSeedTitle("tt6166392", "Wonka", MediaType.MOVIE, "2023"),
        StudioSeedTitle("tt3704428", "Elvis", MediaType.MOVIE, "2022"),
        StudioSeedTitle("tt31193180", "Sinners", MediaType.MOVIE, "2025"),
        StudioSeedTitle("tt12037194", "Furiosa: A Mad Max Saga", MediaType.MOVIE, "2024"),
        StudioSeedTitle("tt6334354", "The Suicide Squad", MediaType.MOVIE, "2021"),
        StudioSeedTitle("tt16426418", "Challengers", MediaType.MOVIE, "2024"),
        StudioSeedTitle("tt10838180", "The Matrix Resurrections", MediaType.MOVIE, "2021"),
        StudioSeedTitle("tt12299608", "Mickey 17", MediaType.MOVIE, "2025"),
        StudioSeedTitle("tt12584954", "Twisters", MediaType.MOVIE, "2024"),
        StudioSeedTitle("tt7660850", "Succession", MediaType.TV_SHOW, "2018"),
        StudioSeedTitle("tt3581920", "The Last of Us", MediaType.TV_SHOW, "2023"),
        StudioSeedTitle("tt11198330", "House of the Dragon", MediaType.TV_SHOW, "2022"),
        StudioSeedTitle("tt13406094", "The White Lotus", MediaType.TV_SHOW, "2021"),
        StudioSeedTitle("tt8772296", "Euphoria", MediaType.TV_SHOW, "2019"),
        StudioSeedTitle("tt11815682", "Hacks", MediaType.TV_SHOW, "2021"),
        StudioSeedTitle("tt2356777", "True Detective", MediaType.TV_SHOW, "2014"),
        StudioSeedTitle("tt0944947", "Game of Thrones", MediaType.TV_SHOW, "2011"),
        StudioSeedTitle("tt0141842", "The Sopranos", MediaType.TV_SHOW, "1999"),
        StudioSeedTitle("tt7366338", "Chernobyl", MediaType.TV_SHOW, "2019"),
        StudioSeedTitle("tt15435876", "The Penguin", MediaType.TV_SHOW, "2024")
    )

    private val disneyPlusCurated = listOf(
        StudioSeedTitle("tt2953050", "Encanto", MediaType.MOVIE, "2021"),
        StudioSeedTitle("tt3521164", "Moana", MediaType.MOVIE, "2016"),
        StudioSeedTitle("tt2294629", "Frozen", MediaType.MOVIE, "2013"),
        StudioSeedTitle("tt3228774", "Cruella", MediaType.MOVIE, "2021"),
        StudioSeedTitle("tt15789038", "Elemental", MediaType.MOVIE, "2023"),
        StudioSeedTitle("tt8097030", "Turning Red", MediaType.MOVIE, "2022"),
        StudioSeedTitle("tt2948372", "Soul", MediaType.MOVIE, "2020"),
        StudioSeedTitle("tt12801262", "Luca", MediaType.MOVIE, "2021"),
        StudioSeedTitle("tt0110357", "The Lion King", MediaType.MOVIE, "1994"),
        StudioSeedTitle("tt1630029", "Avatar: The Way of Water", MediaType.MOVIE, "2022"),
        StudioSeedTitle("tt22022452", "Inside Out 2", MediaType.MOVIE, "2024"),
        StudioSeedTitle("tt6263850", "Deadpool & Wolverine", MediaType.MOVIE, "2024"),
        StudioSeedTitle("tt13622970", "Moana 2", MediaType.MOVIE, "2024"),
        StudioSeedTitle("tt2380307", "Coco", MediaType.MOVIE, "2017"),
        StudioSeedTitle("tt2948356", "Zootopia", MediaType.MOVIE, "2016"),
        StudioSeedTitle("tt0398286", "Tangled", MediaType.MOVIE, "2010"),
        StudioSeedTitle("tt0382932", "Ratatouille", MediaType.MOVIE, "2007"),
        StudioSeedTitle("tt8111088", "The Mandalorian", MediaType.TV_SHOW, "2019"),
        StudioSeedTitle("tt9253284", "Andor", MediaType.TV_SHOW, "2022"),
        StudioSeedTitle("tt9140554", "Loki", MediaType.TV_SHOW, "2021"),
        StudioSeedTitle("tt16026746", "X-Men '97", MediaType.TV_SHOW, "2024"),
        StudioSeedTitle("tt9140560", "WandaVision", MediaType.TV_SHOW, "2021"),
        StudioSeedTitle("tt13622776", "Ahsoka", MediaType.TV_SHOW, "2023"),
        StudioSeedTitle("tt10160804", "Hawkeye", MediaType.TV_SHOW, "2021"),
        StudioSeedTitle("tt10234724", "Moon Knight", MediaType.TV_SHOW, "2022")
    )

    private val marvelStudiosCurated = listOf(
        StudioSeedTitle("tt4154796", "Avengers: Endgame", MediaType.MOVIE, "2019"),
        StudioSeedTitle("tt4154756", "Avengers: Infinity War", MediaType.MOVIE, "2018"),
        StudioSeedTitle("tt0848228", "The Avengers", MediaType.MOVIE, "2012"),
        StudioSeedTitle("tt1843866", "Captain America: The Winter Soldier", MediaType.MOVIE, "2014"),
        StudioSeedTitle("tt3498820", "Captain America: Civil War", MediaType.MOVIE, "2016"),
        StudioSeedTitle("tt2015381", "Guardians of the Galaxy", MediaType.MOVIE, "2014"),
        StudioSeedTitle("tt6791350", "Guardians of the Galaxy Vol. 3", MediaType.MOVIE, "2023"),
        StudioSeedTitle("tt1825683", "Black Panther", MediaType.MOVIE, "2018"),
        StudioSeedTitle("tt10872600", "Spider-Man: No Way Home", MediaType.MOVIE, "2021"),
        StudioSeedTitle("tt6263850", "Deadpool & Wolverine", MediaType.MOVIE, "2024"),
        StudioSeedTitle("tt3501632", "Thor: Ragnarok", MediaType.MOVIE, "2017"),
        StudioSeedTitle("tt0371746", "Iron Man", MediaType.MOVIE, "2008"),
        StudioSeedTitle("tt1211837", "Doctor Strange", MediaType.MOVIE, "2016"),
        StudioSeedTitle("tt9376612", "Shang-Chi and the Legend of the Ten Rings", MediaType.MOVIE, "2021"),
        StudioSeedTitle("tt3480822", "Black Widow", MediaType.MOVIE, "2021"),
        StudioSeedTitle("tt14513804", "Captain America: Brave New World", MediaType.MOVIE, "2025"),
        StudioSeedTitle("tt20969586", "Thunderbolts*", MediaType.MOVIE, "2025"),
        StudioSeedTitle("tt9140554", "Loki", MediaType.TV_SHOW, "2021"),
        StudioSeedTitle("tt9140560", "WandaVision", MediaType.TV_SHOW, "2021"),
        StudioSeedTitle("tt3322312", "Daredevil", MediaType.TV_SHOW, "2015"),
        StudioSeedTitle("tt16026746", "X-Men '97", MediaType.TV_SHOW, "2024"),
        StudioSeedTitle("tt10234724", "Moon Knight", MediaType.TV_SHOW, "2022")
    )

    private val pixarCurated = listOf(
        StudioSeedTitle("tt0114709", "Toy Story", MediaType.MOVIE, "1995"),
        StudioSeedTitle("tt0120363", "Toy Story 2", MediaType.MOVIE, "1999"),
        StudioSeedTitle("tt0435761", "Toy Story 3", MediaType.MOVIE, "2010"),
        StudioSeedTitle("tt1979376", "Toy Story 4", MediaType.MOVIE, "2019"),
        StudioSeedTitle("tt0266543", "Finding Nemo", MediaType.MOVIE, "2003"),
        StudioSeedTitle("tt2277860", "Finding Dory", MediaType.MOVIE, "2016"),
        StudioSeedTitle("tt0317705", "The Incredibles", MediaType.MOVIE, "2004"),
        StudioSeedTitle("tt3606756", "Incredibles 2", MediaType.MOVIE, "2018"),
        StudioSeedTitle("tt0382932", "Ratatouille", MediaType.MOVIE, "2007"),
        StudioSeedTitle("tt0910970", "WALL·E", MediaType.MOVIE, "2008"),
        StudioSeedTitle("tt1049413", "Up", MediaType.MOVIE, "2009"),
        StudioSeedTitle("tt2096673", "Inside Out", MediaType.MOVIE, "2015"),
        StudioSeedTitle("tt22022452", "Inside Out 2", MediaType.MOVIE, "2024"),
        StudioSeedTitle("tt2380307", "Coco", MediaType.MOVIE, "2017"),
        StudioSeedTitle("tt2948372", "Soul", MediaType.MOVIE, "2020"),
        StudioSeedTitle("tt0198781", "Monsters, Inc.", MediaType.MOVIE, "2001"),
        StudioSeedTitle("tt12801262", "Luca", MediaType.MOVIE, "2021"),
        StudioSeedTitle("tt8097030", "Turning Red", MediaType.MOVIE, "2022")
    )

    private val warnerBrosCurated = listOf(
        StudioSeedTitle("tt0468569", "The Dark Knight", MediaType.MOVIE, "2008"),
        StudioSeedTitle("tt1375666", "Inception", MediaType.MOVIE, "2010"),
        StudioSeedTitle("tt0816692", "Interstellar", MediaType.MOVIE, "2014"),
        StudioSeedTitle("tt1160419", "Dune", MediaType.MOVIE, "2021"),
        StudioSeedTitle("tt15239678", "Dune: Part Two", MediaType.MOVIE, "2024"),
        StudioSeedTitle("tt0133093", "The Matrix", MediaType.MOVIE, "1999"),
        StudioSeedTitle("tt0034583", "Casablanca", MediaType.MOVIE, "1942"),
        StudioSeedTitle("tt0099685", "GoodFellas", MediaType.MOVIE, "1990"),
        StudioSeedTitle("tt0083658", "Blade Runner", MediaType.MOVIE, "1982"),
        StudioSeedTitle("tt1877830", "The Batman", MediaType.MOVIE, "2022"),
        StudioSeedTitle("tt1517268", "Barbie", MediaType.MOVIE, "2023"),
        StudioSeedTitle("tt7286456", "Joker", MediaType.MOVIE, "2019"),
        StudioSeedTitle("tt1392190", "Mad Max: Fury Road", MediaType.MOVIE, "2015"),
        StudioSeedTitle("tt0120737", "The Lord of the Rings: The Fellowship of the Ring", MediaType.MOVIE, "2001"),
        StudioSeedTitle("tt0241527", "Harry Potter and the Sorcerer's Stone", MediaType.MOVIE, "2001"),
        StudioSeedTitle("tt31193180", "Sinners", MediaType.MOVIE, "2025"),
        StudioSeedTitle("tt0111161", "The Shawshank Redemption", MediaType.MOVIE, "1994"),
        StudioSeedTitle("tt0114369", "Se7en", MediaType.MOVIE, "1995")
    )

    private val sonyCurated = listOf(
        StudioSeedTitle("tt4633694", "Spider-Man: Into the Spider-Verse", MediaType.MOVIE, "2018"),
        StudioSeedTitle("tt9362722", "Spider-Man: Across the Spider-Verse", MediaType.MOVIE, "2023"),
        StudioSeedTitle("tt0316654", "Spider-Man 2", MediaType.MOVIE, "2004"),
        StudioSeedTitle("tt0145487", "Spider-Man", MediaType.MOVIE, "2002"),
        StudioSeedTitle("tt1285016", "The Social Network", MediaType.MOVIE, "2010"),
        StudioSeedTitle("tt2582802", "Whiplash", MediaType.MOVIE, "2014"),
        StudioSeedTitle("tt0087332", "Ghostbusters", MediaType.MOVIE, "1984"),
        StudioSeedTitle("tt0119654", "Men in Black", MediaType.MOVIE, "1997"),
        StudioSeedTitle("tt1853728", "Django Unchained", MediaType.MOVIE, "2012"),
        StudioSeedTitle("tt0381061", "Casino Royale", MediaType.MOVIE, "2006"),
        StudioSeedTitle("tt1074638", "Skyfall", MediaType.MOVIE, "2012"),
        StudioSeedTitle("tt3890160", "Baby Driver", MediaType.MOVIE, "2017"),
        StudioSeedTitle("tt7131622", "Once Upon a Time in... Hollywood", MediaType.MOVIE, "2019"),
        StudioSeedTitle("tt12593682", "Bullet Train", MediaType.MOVIE, "2022"),
        StudioSeedTitle("tt4495098", "Gran Turismo", MediaType.MOVIE, "2023"),
        StudioSeedTitle("tt0829482", "Superbad", MediaType.MOVIE, "2007"),
        StudioSeedTitle("tt0056172", "Lawrence of Arabia", MediaType.MOVIE, "1962"),
        StudioSeedTitle("tt1502397", "Bad Boys for Life", MediaType.MOVIE, "2020")
    )

    private val a24Curated = listOf(
        StudioSeedTitle("tt6710474", "Everything Everywhere All at Once", MediaType.MOVIE, "2022"),
        StudioSeedTitle("tt4975722", "Moonlight", MediaType.MOVIE, "2016"),
        StudioSeedTitle("tt7784604", "Hereditary", MediaType.MOVIE, "2018"),
        StudioSeedTitle("tt8772262", "Midsommar", MediaType.MOVIE, "2019"),
        StudioSeedTitle("tt4263482", "The Witch", MediaType.MOVIE, "2015"),
        StudioSeedTitle("tt5727208", "Uncut Gems", MediaType.MOVIE, "2019"),
        StudioSeedTitle("tt4925292", "Lady Bird", MediaType.MOVIE, "2017"),
        StudioSeedTitle("tt13238346", "Past Lives", MediaType.MOVIE, "2023"),
        StudioSeedTitle("tt0470752", "Ex Machina", MediaType.MOVIE, "2014"),
        StudioSeedTitle("tt7984734", "The Lighthouse", MediaType.MOVIE, "2019"),
        StudioSeedTitle("tt10638522", "Talk to Me", MediaType.MOVIE, "2022"),
        StudioSeedTitle("tt19770238", "Aftersun", MediaType.MOVIE, "2022"),
        StudioSeedTitle("tt13833688", "The Whale", MediaType.MOVIE, "2022"),
        StudioSeedTitle("tt10633456", "Minari", MediaType.MOVIE, "2020"),
        StudioSeedTitle("tt17279496", "Civil War", MediaType.MOVIE, "2024"),
        StudioSeedTitle("tt7160372", "The Zone of Interest", MediaType.MOVIE, "2023"),
        StudioSeedTitle("tt3170832", "Room", MediaType.MOVIE, "2015"),
        StudioSeedTitle("tt8772296", "Euphoria", MediaType.TV_SHOW, "2019")
    )

    val popularNetworks: List<StudioBrand> = listOf(
        StudioBrand(
            id = "netflix",
            name = "Netflix",
            kind = StudioBrandKind.NETWORK,
            logoRes = R.drawable.logo_network_netflix,
            streamingCatalogId = "nfx",
            matchTerms = listOf("netflix", "nfx"),
            curatedCatalog = netflixCurated
        ),
        StudioBrand(
            id = "apple_tv",
            name = "Apple TV+",
            kind = StudioBrandKind.NETWORK,
            logoRes = R.drawable.logo_network_apple_tv,
            streamingCatalogId = "atp",
            matchTerms = listOf("apple tv", "apple tv+", "apple original", "apple studios"),
            curatedCatalog = appleTvCurated
        ),
        StudioBrand(
            id = "prime_video",
            name = "Prime Video",
            kind = StudioBrandKind.NETWORK,
            logoRes = R.drawable.logo_network_prime_video,
            streamingCatalogId = "amp",
            matchTerms = listOf("prime video", "amazon prime", "amazon studios", "amazon mgm"),
            curatedCatalog = primeVideoCurated
        ),
        StudioBrand(
            id = "hulu",
            name = "Hulu",
            kind = StudioBrandKind.NETWORK,
            logoRes = R.drawable.logo_network_hulu,
            streamingCatalogId = "hlu",
            matchTerms = listOf("hulu", "hulu originals"),
            curatedCatalog = huluCurated
        ),
        StudioBrand(
            id = "paramount_plus",
            name = "Paramount+",
            kind = StudioBrandKind.NETWORK,
            logoRes = R.drawable.logo_network_paramount_plus,
            streamingCatalogId = "pmp",
            matchTerms = listOf("paramount+", "paramount plus", "paramount pictures", "paramount"),
            curatedCatalog = paramountPlusCurated
        ),
        StudioBrand(
            id = "hbo_max",
            name = "HBO Max",
            kind = StudioBrandKind.NETWORK,
            logoRes = R.drawable.logo_network_hbo_max,
            streamingCatalogId = "hbm",
            matchTerms = listOf("hbo", "hbo max", "max originals"),
            curatedCatalog = hboMaxCurated
        ),
        StudioBrand(
            id = "disney_plus",
            name = "Disney+",
            kind = StudioBrandKind.NETWORK,
            logoRes = R.drawable.logo_network_disney_plus,
            streamingCatalogId = "dnp",
            matchTerms = listOf("disney+", "disney plus", "walt disney", "disney"),
            curatedCatalog = disneyPlusCurated
        )
    )

    val popularCompanies: List<StudioBrand> = listOf(
        StudioBrand(
            id = "marvel_studios",
            name = "Marvel Studios",
            kind = StudioBrandKind.COMPANY,
            logoRes = R.drawable.logo_company_marvel_studios,
            wikidataQIds = listOf("Q367466"),
            matchTerms = listOf("marvel studios", "marvel cinematic universe", "marvel"),
            curatedCatalog = marvelStudiosCurated
        ),
        StudioBrand(
            id = "pixar",
            name = "Pixar",
            kind = StudioBrandKind.COMPANY,
            logoRes = R.drawable.logo_company_pixar,
            wikidataQIds = listOf("Q127552"),
            matchTerms = listOf("pixar", "pixar animation"),
            curatedCatalog = pixarCurated
        ),
        StudioBrand(
            id = "warner_bros",
            name = "Warner Bros.",
            kind = StudioBrandKind.COMPANY,
            logoRes = R.drawable.logo_company_warner_bros,
            wikidataQIds = listOf("Q126399"),
            matchTerms = listOf("warner bros", "warner brothers", "warner"),
            curatedCatalog = warnerBrosCurated
        ),
        StudioBrand(
            id = "sony",
            name = "Sony",
            kind = StudioBrandKind.COMPANY,
            logoRes = R.drawable.logo_company_sony,
            wikidataQIds = listOf("Q822314", "Q186941", "Q652390", "Q1416835"),
            matchTerms = listOf("sony pictures", "columbia pictures", "tristar", "sony"),
            curatedCatalog = sonyCurated
        ),
        StudioBrand(
            id = "a24",
            name = "A24",
            kind = StudioBrandKind.COMPANY,
            logoRes = R.drawable.logo_company_a24,
            wikidataQIds = listOf("Q16248298"),
            matchTerms = listOf("a24"),
            curatedCatalog = a24Curated
        )
    )

    val allBrands: List<StudioBrand> = popularNetworks + popularCompanies

    fun findById(id: String): StudioBrand? = allBrands.firstOrNull { it.id == id }
}
