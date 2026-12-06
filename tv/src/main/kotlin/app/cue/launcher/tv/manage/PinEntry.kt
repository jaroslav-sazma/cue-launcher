package app.cue.launcher.tv.manage

// The PIN page of a child's profile: a PIN is chosen and repeated the first time, entered after.
sealed interface PinStage {
    data object Choose : PinStage

    data class Repeat(val first: String) : PinStage

    data object Enter : PinStage
}

// What a submitted entry asks of the page.
sealed interface PinStep {
    data object Invalid : PinStep

    data object Mismatch : PinStep

    data object AskAgain : PinStep

    data class Store(val pin: String) : PinStep

    data class Check(val pin: String) : PinStep
}

fun firstPinStage(hasPin: Boolean): PinStage = if (hasPin) PinStage.Enter else PinStage.Choose

// The stage after an entry, with what the page then does.
fun pinStep(stage: PinStage, entry: String): Pair<PinStage, PinStep> = when (stage) {
    PinStage.Choose ->
        if (PinGate.isPin(entry)) PinStage.Repeat(entry) to PinStep.AskAgain else stage to PinStep.Invalid
    is PinStage.Repeat ->
        if (entry == stage.first) stage to PinStep.Store(entry) else PinStage.Choose to PinStep.Mismatch
    PinStage.Enter -> stage to PinStep.Check(entry)
}
