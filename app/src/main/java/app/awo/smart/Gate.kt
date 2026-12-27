package app.awo.smart

import app.awo.edit.Edit
import app.awo.edit.OnlineReply
import app.awo.edit.Pre
import app.awo.edit.Usage

/** Why there was no online answer, in words for the user. */
enum class Refused(val says: String) {
    Off("Online mode is off."), NoKey("Add your API key first."), Cap("This month's limit is reached. Using on-device results."),
    BadKey("That key didn't work. Check it and paste it again."), Offline("You're offline, so A\u0300wo\u0323\u0300 used on-device results."),
    Busy("The service is busy, so on-device results are used."), Odd("The answer didn't make sense, so on-device results are used."),
}

sealed interface Outcome {
    data class Got(val answer: OnlineReply.Answer) : Outcome
    data class Not(val why: Refused) : Outcome
}

/** Something that can carry one question out of the phone and bring the answer back. The real one is [Claude]. */
interface Courier {
    class Failed(val why: Refused) : Exception(why.name)
    suspend fun ask(key: String, jpeg: ByteArray, question: String): String
}

/**
 * The only way out of the phone. Nothing is built, encoded or sent until online mode is on, there is a key and the
 * month's limit has room; with it off, the courier is never even made. That is what OfflineTest checks.
 */
class Gate(
    private val on: () -> Boolean, private val key: () -> String?, private val usage: () -> Usage, private val count: () -> Unit, private val courier: () -> Courier,
) {
    suspend fun fit(look: String, values: Edit, pre: Pre, preview: suspend () -> ByteArray, onLeaving: () -> Unit = {}): Outcome {
        if (!on()) return Outcome.Not(Refused.Off)
        val k = key() ?: return Outcome.Not(Refused.NoKey)
        if (usage().full) return Outcome.Not(Refused.Cap)
        return try {
            val jpeg = preview()
            onLeaving()
            val said = courier().ask(k, jpeg, OnlineReply.ask(look, values, pre)); count()
            OnlineReply.read(said, values)?.let { Outcome.Got(it) } ?: Outcome.Not(Refused.Odd)
        } catch (e: Courier.Failed) { if (e.why != Refused.Offline) count(); Outcome.Not(e.why) }   // offline, nothing left the phone
    }
}
