package app.cue.launcher.system.tvmanage

import app.cue.launcher.data.tv.PairedTv
import app.cue.launcher.data.tv.TvConfig
import app.cue.launcher.data.tv.TvConfigChecks
import app.cue.launcher.data.tv.TvConfigCodec
import app.cue.launcher.data.tv.TvSyncRules
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

// One contact with a TV, over a session already open: what waits goes first, as one put made over
// the version it was edited on; then the TV's state and configuration are read back, whatever came of
// the put. A version conflict is settled the simple way — the TV wins, the phone's edits go, and the
// user applies them again to what the TV holds now. What the phone can tell the TV would turn down
// is not sent at all: the edits stay for the user to fix, and the problems say where.
object TvSyncFlow {

    enum class Push { NONE, APPLIED, CONFLICT, REFUSED, INVALID }

    class Result(val tv: PairedTv, val push: Push, val problems: List<String> = emptyList())

    fun run(tv: PairedTv, conversation: TvConversation, openKey: (PairedTv) -> String?, now: Long): Result {
        val config = tv.config
        val version = tv.baseVersion
        val problems = config?.takeIf { tv.hasPending }?.let { TvConfigChecks.problems(it, tv.stateOrNull) }.orEmpty()
        val push = when {
            problems.isNotEmpty() -> Push.INVALID
            tv.hasPending && config != null && version != null -> put(tv, config, version, conversation, openKey)
            else -> Push.NONE
        }
        val current = when (push) {
            Push.APPLIED -> TvSyncRules.pushed(tv)
            Push.CONFLICT -> TvSyncRules.conflicted(tv)
            Push.REFUSED -> TvSyncRules.refused(tv)
            Push.NONE, Push.INVALID -> tv
        }
        val state = conversation.request("state").takeIf { it.type == "state" }
        val answer = conversation.request("config-get")
        val pulled = (answer["config"] as? JsonObject)?.takeIf { answer.type == "config" }
        val pulledVersion = (answer["version"] as? JsonPrimitive)?.takeUnless { it.isString }?.longOrNull
        if (pulled == null || pulledVersion == null) protocolError("config-get answered ${answer.type}")
        return Result(TvSyncRules.pulled(current, state, pulledVersion, pulled, now), push, problems)
    }

    private fun put(
        tv: PairedTv,
        config: TvConfig,
        version: Long,
        conversation: TvConversation,
        openKey: (PairedTv) -> String?,
    ): Push {
        val setKey = if (tv.newsKey != null) openKey(tv) else null
        val body = TvConfigCodec.encodePut(config, setKey = setKey, removeKey = tv.removeKey)
        val answer = conversation.request(
            "config-put",
            buildJsonObject {
                put("ifVersion", version)
                put("config", body)
            },
        )
        return when {
            answer.type == "put-ok" -> Push.APPLIED
            answer.type == "error" && answer.code == "version-conflict" -> Push.CONFLICT
            else -> Push.REFUSED
        }
    }

    private val JsonObject.code: String? get() = (this["code"] as? JsonPrimitive)?.takeIf { it.isString }?.content
}
