package io.lucarne.tv

import io.lucarne.tv.data.Tmdb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Module TMDB : logo (fr, sinon en, sinon sans texte), distribution d'une série, épisodes, durée. */
class TmdbTest {
    private val tv = """{"name":"Ghosts : Fantômes à la maison","first_air_date":"2021-10-07","overview":"Sam hérite d'un manoir…","backdrop_path":"/fond.jpg",
      "genres":[{"name":"Comédie"}],"number_of_seasons":5,"episode_run_time":[22],"created_by":[{"name":"Joe Port"}],
      "images":{"logos":[{"iso_639_1":"en","file_path":"/logo_en.png","vote_average":5.2},{"iso_639_1":"fr","file_path":"/logo_fr.png","vote_average":3.1},
                         {"iso_639_1":null,"file_path":"/logo_neutre.png","vote_average":9}]},
      "aggregate_credits":{"cast":[{"name":"Rose McIver","roles":[{"character":"Samantha"}],"profile_path":"/rose.jpg"},{"name":"Sans photo","roles":[]}]}}"""

    @Test fun serie() {
        val i = Tmdb.parseDetails(tv)
        assertEquals("https://image.tmdb.org/t/p/w500/logo_fr.png", i.logo)   // le logo français passe avant l'anglais, même moins bien noté
        assertEquals("https://image.tmdb.org/t/p/w1280/fond.jpg", i.backdrop)
        assertEquals("2021", i.year); assertEquals(5, i.seasons); assertEquals(22, i.runtimeMin); assertEquals("Joe Port", i.director)
        assertEquals("Samantha", i.cast[0].role); assertEquals("https://image.tmdb.org/t/p/w185/rose.jpg", i.cast[0].photo)
        assertNull(i.cast[1].photo)
    }

    @Test fun logoSansTexteEnDernier() {
        assertEquals("/logo_neutre.png", Tmdb.pickLogo(kotlinx.serialization.json.Json.parseToJsonElement(
            """{"logos":[{"iso_639_1":"de","file_path":"/de.png"},{"iso_639_1":null,"file_path":"/logo_neutre.png"}]}""") as kotlinx.serialization.json.JsonObject))
    }

    @Test fun episodes() {
        val e = Tmdb.parseSeason("""{"episodes":[{"episode_number":1,"name":"L'héritage","still_path":"/e1.jpg","runtime":23},{"episode_number":2,"name":null}]}""")
        assertEquals(2, e.size); assertEquals("https://image.tmdb.org/t/p/w300/e1.jpg", e[0].still); assertNull(e[1].still)
    }

    @Test fun tendancesSansPersonnes() {
        val r = Tmdb.parseTrending("""{"results":[{"media_type":"movie","id":1,"title":"A","release_date":"2026-01-02"},
            {"media_type":"person","id":9,"name":"X"},{"media_type":"tv","id":2,"name":"B","first_air_date":"2025-05-05"}]}""")
        assertEquals(listOf("movie:1", "tv:2"), r.map { it.type + ":" + it.id })
        assertEquals("B", r[1].title)
    }

    @Test fun acteurFilmographieDedoublonneeEtTriee() {
        val p = Tmdb.parsePerson("""{"name":"Rose McIver","profile_path":"/r.jpg","known_for_department":"Acting","combined_credits":{
            "cast":[{"media_type":"tv","id":126027,"name":"Ghosts","character":"Samantha","popularity":50},
                    {"media_type":"movie","id":7,"title":"Lovely Bones","character":"Lindsey","popularity":80},
                    {"media_type":"tv","id":126027,"name":"Ghosts","character":"Sam (voix)","popularity":50}],
            "crew":[{"media_type":"movie","id":8,"title":"Court","job":"Producer","popularity":1}]}}""")
        assertEquals("Rose McIver", p.name); assertEquals("https://image.tmdb.org/t/p/w342/r.jpg", p.photo)
        assertEquals(listOf(7, 126027, 8), p.credits.map { it.id })
        assertEquals("Samantha", p.credits[1].role)
    }

    @Test fun sagaDansLOrdreEtCollectionDuFilm() {
        val parts = Tmdb.parseCollection("""{"parts":[{"id":3,"title":"C","release_date":""},{"id":2,"title":"B","release_date":"2004-01-01"},{"id":1,"title":"A","release_date":"2001-01-01"}]}""")
        assertEquals(listOf(1, 2, 3), parts.map { it.id })
        val i = Tmdb.parseDetails("""{"title":"A","belongs_to_collection":{"id":10,"name":"La saga A"},"credits":{"cast":[{"id":42,"name":"Acteur","character":"Lui"}]}}""")
        assertEquals(10, i.collection); assertEquals("La saga A", i.collectionName); assertEquals(42, i.cast[0].id)
    }
}
