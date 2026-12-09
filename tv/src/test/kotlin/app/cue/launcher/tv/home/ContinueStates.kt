package app.cue.launcher.tv.home

import app.cue.launcher.tv.continuewatching.ContinueItem
import app.cue.launcher.tv.continuewatching.ContinueOrigin
import app.cue.launcher.tv.continuewatching.ContinueState

// Titles as the row gets them once every source was read, so each may prune its hidden titles.
internal fun allRead(items: List<ContinueItem>) = ContinueState.Items(items, read = ContinueOrigin.entries.toSet())
