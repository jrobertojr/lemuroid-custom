package com.swordfish.lemuroid.lib.controller

import com.swordfish.lemuroid.lib.library.CoreID
import com.swordfish.lemuroid.lib.library.SystemID
import com.swordfish.lemuroid.lib.library.db.entity.Game
import java.util.Locale

/**
 * High-precision detector for Arcade (FBNeo / MAME) driving and racing games.
 *
 * Precision is favored over recall: unrecognized or ambiguous games must keep
 * Lemuroid's standard universal Arcade controller layout instead of receiving
 * a steering wheel layout by mistake.
 */
object ArcadeRacingDetector {
    private val PARENS_OR_BRACKETS = Regex("\\s*[(\\[][^)\\]]*[)\\]]")

    // Genres and titles that must never receive the steering-wheel layout via generic words.
    private val NEGATIVE_TITLE_REGEX =
        Regex(
            "\\b(" +
                "quiz|horse|jockey|derby|mahjong|poker|slot|pinball|bowling|golf|tennis|" +
                "soccer|football|baseball|basketball|boxing|wrestling|kombat|brawl|pachinko|" +
                "chess|tetris|puzzle|fighter|fighting|" +
                "rail\\s*chase|lock'?n'?chase|lock\\s+n\\s+chase|cheese\\s+chase|" +
                "rally[\\s-]*x|new\\s+rally|taxi\\s+driver|battle\\s+race|masked\\s+riders|" +
                "sunset\\s+riders|cadillacs|after\\s+burner|out\\s+zone|scud\\s+hammer|radical\\s+radial" +
                ")\\b",
            RegexOption.IGNORE_CASE,
        )

    // Unambiguous Arcade racing/driving franchises and titles (checked on title stripped of tags).
    private val WHITELIST_TITLE_REGEX =
        Regex(
            "\\b(" +
                "out\\s*run|outrunners|hang[\\s-]*on|chase\\s*h\\.?q\\.?|pole\\s*position|" +
                "power\\s*drift|rad\\s*mobile|rad\\s*rally|daytona\\s*usa|sega\\s*rally|" +
                "virtua\\s*racing|ridge\\s*racer|rave\\s*racer|cruis'?n|monaco\\s*gp|" +
                "wec\\s*le\\s*mans|final\\s*lap|cisco\\s*heat|continental\\s*circus|" +
                "super\\s*off[\\s-]*road|off[\\s-]*road\\s*challenge|indy\\s*heat|indy\\s*500|" +
                "road\\s*fighter|road\\s*blasters|roadblasters|spy\\s*hunter|" +
                "hard\\s*drivin|race\\s*drivin|california\\s*speed|san\\s*francisco\\s*rush|" +
                "over\\s*top|neo\\s*drift\\s*out|drift\\s*out|thrash\\s*rally|world\\s*rally|" +
                "1000\\s*miglia|mille\\s*miglia|1000\\s*miles\\s*rally|" +
                "f-?1\\s*grand\\s*prix|f-?1\\s*dream|f-?1\\s*exhaust|f-?1\\s*super\\s*lap|f-?1\\s*race|" +
                "super\\s*formula|grand\\s*prix\\s*star|world\\s*grand\\s*prix|gp\\s*rider|" +
                "suzuka\\s*8\\s*hours|manx\\s*tt|enduro\\s*racer|super\\s*sprint|championship\\s*sprint|" +
                "hot\\s*chase|super\\s*chase|top\\s*speed|big\\s*run|racing\\s*beat|racing\\s*hero|" +
                "rough\\s*racer|redline\\s*racer|top\\s*racer|laguna\\s*racer|rad\\s*racer|" +
                "rally\\s*bike|crazy\\s*rally|safari\\s*rally|flag\\s*rally|led\\s*storm|" +
                "buggy\\s*challenge|buggy\\s*boy|speed\\s*buggy|american\\s*speedway|" +
                "night\\s*driver|driving\\s*force|ground\\s*effects|double\\s*axle|" +
                "slip\\s*stream|hot\\s*rod|over\\s*drive|a\\.?b\\.?\\s*cop|" +
                "special\\s*criminal\\s*investigation|scud\\s*race|dirt\\s*dash|" +
                "winning\\s*run|ace\\s*driver|hydro\\s*thunder|f-?zero" +
                ")\\b",
            RegexOption.IGNORE_CASE,
        )

    private val GENERAL_RACING_TITLE_REGEX =
        Regex(
            "\\b(racing|racer|grand\\s+prix|formula\\s*1|motocross|superbike|speedway|kart|rallye?)\\b",
            RegexOption.IGNORE_CASE,
        )

    // Exact ROM shortnames where prefix matching would be too broad (e.g., radr -> radrad, scud -> scudhamm).
    private val RACING_ROM_EXACT =
        setOf(
            "sci", "scia", "scij", "sciu",
            "vr",
            "radm", "radmu", "radmj",
            "radr", "radrj", "radru",
            "scud", "scuda", "scudj", "scudplus", "scudplusa",
        )

    // Verified MAME/FBNeo shortname prefixes for genuine racing/driving sets and their clones.
    private val RACING_ROM_PREFIXES =
        listOf(
            "outrun", "toutrun", "orunners",
            "hangon", "shangon", "enduror", "endurob",
            "gprider", "rachero", "abcop", "slipstrm",
            "smgp", "pdrift", "srally", "daytona", "manxtt",
            "f1en", "f1lap", "f1dream", "f1gp",
            "chasehq", "superchs", "contcirc", "contcrcu",
            "topspeed", "topsped", "wecleman", "wgp",
            "groundfx", "dblaxle", "cbombers", "racingb",
            "buggychl", "buggycht", "polepos", "poleps2",
            "finallap", "finalap", "finlap",
            "ridgerac", "raverac", "acedrvr", "dirtdash", "winrun",
            "suzuka8h", "suzuk8h",
            "crusnusa", "crusnu", "crusnwld", "crusnw",
            "calspeed", "sfrush", "offroad",
            "ssprint", "csprint", "sprint1", "sprint2", "sprint4", "sprint8",
            "badlands", "roadblst", "indyheat", "harddriv", "racedriv",
            "cischeat", "bigrun", "gtmr",
            "neodrift", "driftout", "drifto94", "overtop", "trally", "wrally",
            "hotchase", "hotrod", "overdriv", "sformula", "tail2nos",
            "roadf", "spyhunt", "spyhnt2", "ledstorm", "leds2011",
            "buggyboy", "speedbug", "amspdwy", "redlin2p", "roughrac",
            "superbik", "topracer", "drivfrc", "nitedrvr", "lagunar",
            "pitnrun", "rallybik", "crzrally", "safarir", "flagrall",
            "pc_radrc", "pc_radr2",
        )

    // Control compatibility is deliberately separate from genre detection below.
    // Primary sources (FBNeo):
    // https://github.com/libretro/FBNeo/blob/master/src/burn/drv/sega/d_outrun.cpp
    // ShangonInputList: Steering, Accelerator, Brake, Super Charger (fire 3).
    // https://github.com/libretro/FBNeo/blob/master/src/burner/libretro/retro_input.cpp
    // Those inputs map to analog-left, R2, L2 and Y respectively, all exposed by ArcadeRacing.
    // Out Run is intentionally absent: its Gear Shift maps to R, which this touch layout lacks.
    // No compatibility is inferred for MAME/FBA, title matches, or unknown clone suffixes.
    private val FBNEO_STEERING_ROM_ALLOWLIST =
        setOf("shangon", "shangon1", "shangon2", "shangon3", "shangon3d", "shangoneh", "shangonle", "shangonleeh")

    fun supportsSteeringWheelLayout(game: Game, coreID: CoreID): Boolean =
        game.systemId == SystemID.FBNEO.dbname && coreID == CoreID.FBNEO &&
            romBase(game.fileName) in FBNEO_STEERING_ROM_ALLOWLIST

    private fun romBase(fileName: String?): String =
        fileName?.substringAfterLast('/')?.substringAfterLast('\\')
            ?.substringBeforeLast('.')?.trim()?.lowercase(Locale.ROOT).orEmpty()

    fun isArcadeSystem(systemId: SystemID): Boolean =
        systemId == SystemID.FBNEO || systemId == SystemID.MAME2003PLUS

    fun isArcadeSystem(systemId: String): Boolean =
        systemId == SystemID.FBNEO.dbname || systemId == SystemID.MAME2003PLUS.dbname

    fun isRacingGame(game: Game): Boolean {
        if (!isArcadeSystem(game.systemId)) {
            return false
        }
        return isRacingArcadeTitleOrRom(title = game.title, fileName = game.fileName)
    }

    fun isRacingArcadeTitleOrRom(
        title: String?,
        fileName: String?,
    ): Boolean {
        val romBase = romBase(fileName)

        if (romBase.isNotEmpty() && (romBase in RACING_ROM_EXACT || RACING_ROM_PREFIXES.any { romBase.startsWith(it) })) {
            return true
        }

        val cleanTitle = PARENS_OR_BRACKETS.replace(title.orEmpty(), "").trim()
        if (cleanTitle.isEmpty()) {
            return false
        }

        if (WHITELIST_TITLE_REGEX.containsMatchIn(cleanTitle)) {
            return true
        }

        if (NEGATIVE_TITLE_REGEX.containsMatchIn(cleanTitle)) {
            return false
        }

        return GENERAL_RACING_TITLE_REGEX.containsMatchIn(cleanTitle)
    }
}
