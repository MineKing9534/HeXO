package de.mineking.hexo.web.pages.sessions

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.varabyte.kobweb.compose.css.ariaHidden
import com.varabyte.kobweb.compose.css.ariaInvalid
import com.varabyte.kobweb.compose.css.ariaLabel
import com.varabyte.kobweb.compose.ui.Modifier
import com.varabyte.kobweb.compose.ui.attrsModifier
import com.varabyte.kobweb.compose.ui.modifiers.ariaHidden
import com.varabyte.kobweb.core.rememberPageContext
import com.varabyte.kobweb.silk.components.icons.lucide.LucideArrowRight
import com.varabyte.kobweb.silk.components.icons.lucide.LucideChevronDown
import com.varabyte.kobweb.silk.components.icons.lucide.LucideClock
import com.varabyte.kobweb.silk.components.icons.lucide.LucideSparkles
import de.mineking.hexo.game.model.TimeControl
import de.mineking.hexo.game.model.game.FirstPlayer
import de.mineking.hexo.game.model.game.GameMode
import de.mineking.hexo.game.model.game.GameOptions
import de.mineking.hexo.game.model.game.GameVisibility
import de.mineking.hexo.game.model.session.MutableSessionRepository
import de.mineking.hexo.utils.types.EntityState
import de.mineking.hexo.web.components.Color
import de.mineking.hexo.web.components.cards.Card
import de.mineking.hexo.web.components.cards.CardButton
import de.mineking.hexo.web.components.colorButtonClasses
import de.mineking.hexo.web.components.controls.Dialog
import de.mineking.hexo.web.components.controls.TextInput
import de.mineking.hexo.web.components.navigation.PageHero
import de.mineking.hexo.web.components.navigation.PageHeroAccent
import de.mineking.hexo.web.components.solidButtonClasses
import de.mineking.hexo.web.layout.AppRoute
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.jetbrains.compose.web.attributes.disabled
import org.jetbrains.compose.web.dom.Button
import org.jetbrains.compose.web.dom.Div
import org.jetbrains.compose.web.dom.Span
import org.jetbrains.compose.web.dom.Text
import kotlin.time.Duration.Companion.seconds

private data class LobbyGameOptions(
    override val visibility: GameVisibility,
    override val timeControl: TimeControl,
    override val mode: GameMode = GameMode.Casual,
    override val firstPlayer: FirstPlayer,
) : GameOptions

@Composable
internal fun LobbyCreateCard(sessionRepository: MutableSessionRepository?) {
    var visibility by remember { mutableStateOf(GameVisibility.Public) }
    var timeSettings by remember { mutableStateOf(LobbyTimeSettings()) }
    var mode by remember { mutableStateOf<GameMode>(GameMode.Casual) }
    var firstPlayer by remember { mutableStateOf(FirstPlayer.Alternate) }
    var createDialogOpen by remember { mutableStateOf(false) }
    val options = LobbyGameOptions(visibility, timeSettings.timeControl, mode, firstPlayer)

    fun onSettingsChange(newVisibility: GameVisibility, newTimeSettings: LobbyTimeSettings) {
        visibility = newVisibility
        timeSettings = newTimeSettings
    }

    fun onModeChange(newMode: GameMode) {
        mode = newMode
    }

    fun onFirstPlayerChange(newFirstPlayer: FirstPlayer) {
        firstPlayer = newFirstPlayer
    }

    Div({ classes("flex", "min-w-0", "flex-col", "gap-5") }) {
        MobileLobbyCreateTrigger { createDialogOpen = true }
        DesktopLobbyCreateCard(
            sessionRepository,
            options,
            mode,
            firstPlayer,
            visibility,
            timeSettings,
            ::onModeChange,
            ::onFirstPlayerChange,
            ::onSettingsChange,
        )
    }

    if (createDialogOpen) {
        Dialog(
            title = "Create a lobby",
            supportingText = "Choose your game settings and open a session for others to join.",
            onClose = { createDialogOpen = false },
        ) {
            LobbyCreateSettings(
                sessionRepository,
                options,
                mode,
                firstPlayer,
                visibility,
                timeSettings,
                ::onModeChange,
                ::onFirstPlayerChange,
                ::onSettingsChange,
            )
        }
    }
}

@Composable
private fun MobileLobbyCreateTrigger(onClick: () -> Unit) {
    CardButton({
        classes(
            "group", "flex", "w-full", "cursor-pointer", "items-center", "gap-3", "p-4", "text-left",
            "focus-visible:outline-none", "focus-visible:ring-2", "focus-visible:ring-emerald-400/50", "xl:hidden",
        )
        attr("aria-haspopup", "dialog")
        onClick { onClick() }
    }) {
        Span({
            classes(
                "grid", "size-11", "shrink-0", "place-items-center", "rounded-xl", "border", "border-emerald-400/25",
                "bg-emerald-400/10", "text-emerald-300",
            )
        }) {
            LucideSparkles(Modifier.ariaHidden().attrsModifier { classes("size-5") })
        }
        Div({ classes("min-w-0", "flex-1") }) {
            Span({ classes("block", "font-bold", "text-slate-100") }) { Text("Create a lobby") }
            Span({ classes("mt-0.5", "block", "text-xs", "leading-relaxed", "text-slate-400") }) {
                Text("Choose game settings and open a session.")
            }
        }
        LucideArrowRight(
            Modifier.ariaHidden().attrsModifier {
                classes("size-5", "shrink-0", "text-slate-400", "transition-transform", "group-hover:translate-x-0.5")
            },
        )
    }
}

@Composable
private fun DesktopLobbyCreateCard(
    sessionRepository: MutableSessionRepository?,
    options: GameOptions,
    mode: GameMode,
    firstPlayer: FirstPlayer,
    visibility: GameVisibility,
    timeSettings: LobbyTimeSettings,
    onModeChange: (GameMode) -> Unit,
    onFirstPlayerChange: (FirstPlayer) -> Unit,
    onSettingsChange: (GameVisibility, LobbyTimeSettings) -> Unit,
) {
    Div({ classes("hidden", "min-w-0", "flex-col", "gap-5", "xl:flex") }) {
        PageHero(
            eyebrow = "Start playing",
            title = "Create a lobby",
            description = "Choose your game settings and open a session for others to join.",
            accent = PageHeroAccent.Emerald,
            compact = true,
        ) {
            LucideSparkles(Modifier.ariaHidden().attrsModifier { classes("size-6") })
        }

        Card({ classes("w-full", "overflow-hidden", "border-slate-700", "bg-slate-900/95", "p-4", "sm:p-5") }) {
            LobbyCreateSettings(
                sessionRepository,
                options,
                mode,
                firstPlayer,
                visibility,
                timeSettings,
                onModeChange,
                onFirstPlayerChange,
                onSettingsChange,
            )
        }
    }
}

@Composable
private fun LobbyCreateSettings(
    sessionRepository: MutableSessionRepository?,
    options: GameOptions,
    mode: GameMode,
    firstPlayer: FirstPlayer,
    visibility: GameVisibility,
    timeSettings: LobbyTimeSettings,
    onModeChange: (GameMode) -> Unit,
    onFirstPlayerChange: (FirstPlayer) -> Unit,
    onSettingsChange: (GameVisibility, LobbyTimeSettings) -> Unit,
) {
    var advancedSettingsOpen by remember { mutableStateOf(false) }

    Div({ classes("flex", "flex-col", "gap-4") }) {
        LobbyVisibilityOptions(visibility) { onSettingsChange(it, timeSettings) }
        LobbyTimeControlOptions(timeSettings.mode) { onSettingsChange(visibility, timeSettings.copy(mode = it)) }
        Div({
            classes("h-36", "rounded-xl", "border", "border-slate-700/70", "bg-slate-950/40", "p-2", "sm:h-20")
        }) {
            LobbyTimeControlSettings(timeSettings) { onSettingsChange(visibility, it) }
        }
        Div({ classes("rounded-xl", "border", "border-slate-700/80", "bg-slate-800/40", "p-3", "transition-colors") }) {
            Button({
                attr("type", "button")
                attr("aria-expanded", advancedSettingsOpen.toString())
                classes(
                    "flex", "w-full", "cursor-pointer", "items-center", "justify-between", "gap-3", "rounded-lg", "text-left",
                    "focus:outline-none", "focus-visible:ring-2", "focus-visible:ring-emerald-400/40",
                )
                onClick { advancedSettingsOpen = !advancedSettingsOpen }
            }) {
                Div({ classes("min-w-0") }) {
                    Span({ classes("block", "text-sm", "font-semibold", "text-slate-100") }) {
                        Text("Advanced settings")
                    }
                    Span({ classes("mt-0.5", "block", "text-xs", "text-slate-300") }) {
                        Text("Game mode: ${mode.label()} · First player: ${firstPlayer.name}")
                    }
                }
                LucideChevronDown(Modifier.ariaHidden().attrsModifier {
                    classes("size-4", "shrink-0", "text-slate-300", "transition-transform", "duration-200")
                    if (advancedSettingsOpen) classes("rotate-180")
                })
            }
            Div({
                classes("grid", "overflow-hidden", "transition-all", "duration-200", "ease-in-out")
                style {
                    property("grid-template-rows", if (advancedSettingsOpen) "1fr" else "0fr")
                    property("opacity", if (advancedSettingsOpen) "1" else "0")
                }
                attr("aria-hidden", (!advancedSettingsOpen).toString())
                if (!advancedSettingsOpen) attr("inert", "")
            }) {
                Div({ classes("min-h-0", "overflow-hidden") }) {
                    Div({ classes("mt-3", "flex", "flex-col", "gap-4", "border-t", "border-slate-700/80", "pt-3") }) {
                        LobbyModeOptions(mode, onModeChange)
                        LobbyFirstPlayerOptions(firstPlayer, onFirstPlayerChange)
                    }
                }
            }
        }
        CreateLobbyAction(sessionRepository, options)
    }
}

@Composable
private fun LobbyModeOptions(selected: GameMode, onSelect: (GameMode) -> Unit) {
    OptionGroup("Game mode") {
        ChoiceCard(
            title = "Casual",
            description = "Normal games count toward stats and appear in game history.",
            selected = selected == GameMode.Casual,
            onClick = { onSelect(GameMode.Casual) },
        )
        ChoiceCard(
            title = "Testing",
            description = "Does not affect stats; games appear only in this session’s history.",
            selected = selected == GameMode.Testing,
            onClick = { onSelect(GameMode.Testing) },
        )
    }
}

@Composable
private fun LobbyFirstPlayerOptions(selected: FirstPlayer, onSelect: (FirstPlayer) -> Unit) {
    OptionGroup("First player", columns = 4) {
        FirstPlayer.entries.forEach { option ->
            ChoiceCard(
                title = option.name,
                description = option.description(),
                selected = selected == option,
                onClick = { onSelect(option) },
            )
        }
    }
}

private fun GameMode.label() = when (this) {
    is GameMode.Casual -> "Casual"
    is GameMode.Rated -> "Rated"
    is GameMode.Testing -> "Testing"
    is GameMode.Tournament -> "Tournament"
}

private fun FirstPlayer.description() = when (this) {
    FirstPlayer.Host -> "The lobby creator starts every game."
    FirstPlayer.Guest -> "The other player starts every game."
    FirstPlayer.Random -> "Choose a random starter for every game."
    FirstPlayer.Alternate -> "Random first game, then switch the starter after each rematch."
}

@Composable
private fun LobbyVisibilityOptions(selected: GameVisibility, onSelect: (GameVisibility) -> Unit) {
    OptionGroup("Visibility") {
        ChoiceCard(
            title = "Public lobby",
            description = "Listed in the live browser.",
            selected = selected == GameVisibility.Public,
            onClick = { onSelect(GameVisibility.Public) },
        )
        ChoiceCard(
            title = "Private lobby",
            description = "Hidden until shared directly.",
            selected = selected == GameVisibility.Private,
            onClick = { onSelect(GameVisibility.Private) },
        )
    }
}

@Composable
private fun LobbyTimeControlOptions(selected: LobbyTimeControlMode, onSelect: (LobbyTimeControlMode) -> Unit) {
    OptionGroup("Time control", columns = 3) {
        ChoiceCard(
            title = "Match based",
            description = "A main clock with an increment after each turn.",
            selected = selected == LobbyTimeControlMode.Match,
            onClick = { onSelect(LobbyTimeControlMode.Match) },
        )
        ChoiceCard(
            title = "Turn based",
            description = "A time limit for each turn.",
            selected = selected == LobbyTimeControlMode.Turn,
            onClick = { onSelect(LobbyTimeControlMode.Turn) },
        )
        ChoiceCard(
            title = "Unlimited",
            description = "No clock will be configured.",
            selected = selected == LobbyTimeControlMode.Unlimited,
            onClick = { onSelect(LobbyTimeControlMode.Unlimited) },
        )
    }
}

@Composable
private fun CreateLobbyAction(sessionRepository: MutableSessionRepository?, options: GameOptions) {
    val pageContext = rememberPageContext()
    val coroutineScope = rememberCoroutineScope()
    var isCreating by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    errorMessage?.let { error ->
        Div({ classes("text-sm", "text-rose-300") }) { Text(error) }
    }
    Button({
        val canCreate = sessionRepository != null && !isCreating
        classes(
            "group", "inline-flex", "w-full", "items-center", "justify-center", "gap-2", "rounded-xl", "border",
            "px-4", "py-3", "text-sm", "font-bold", "transition-colors",
        )
        solidButtonClasses(Color.Yellow, canCreate)
        if (!canCreate) disabled()
        attr("aria-busy", isCreating.toString())
        onClick {
            sessionRepository?.let { repository ->
                isCreating = true
                errorMessage = null
                coroutineScope.launch {
                    try {
                        when (val state = repository.createSession(options).first { it !is EntityState.Loading }) {
                            is EntityState.Data -> pageContext.router.navigateTo(AppRoute.Session(state.value.id).href)
                            is EntityState.Error -> errorMessage = "Could not create the lobby. Please try again."
                            is EntityState.Failed -> errorMessage = state.exception.message ?: "Could not create the lobby."
                            EntityState.Loading -> Unit
                        }
                    } finally {
                        isCreating = false
                    }
                }
            }
        }
    }) {
        Text(if (isCreating) "Creating lobby…" else "Create lobby")
        if (!isCreating) {
            LucideArrowRight(Modifier.ariaHidden().attrsModifier {
                classes("size-4", "transition-transform", "group-hover:translate-x-1", "group-focus-visible:translate-x-1")
            })
        }
    }
}

@Composable
private fun OptionGroup(label: String, columns: Int = 2, content: @Composable () -> Unit) {
    Div {
        Span({ classes("mb-2", "block", "text-[10px]", "font-medium", "uppercase", "tracking-[0.2em]", "text-slate-400") }) {
            Text(label)
        }
        Div({
            classes("grid", "gap-2")
            when (columns) {
                3 -> classes("grid-cols-1", "sm:grid-cols-3")
                4 -> classes("grid-cols-4")
                else -> classes("grid-cols-2")
            }
        }) {
            content()
        }
    }
}

@Composable
private fun ChoiceCard(title: String, description: String, selected: Boolean, onClick: () -> Unit) {
    Button({
        classes(
            "flex", "min-w-0", "cursor-pointer", "items-start", "gap-2", "rounded-xl", "border", "p-3",
            "text-left", "transition-colors", "focus:outline-none", "focus-visible:ring-2", "focus-visible:ring-emerald-400/40",
        )
        if (selected) {
            classes("border-emerald-400/35", "bg-emerald-400/8")
        } else {
            classes("border-slate-800", "bg-slate-950/30", "hover:border-slate-600", "hover:bg-slate-800/40")
        }
        attr("aria-pressed", selected.toString())
        onClick { onClick() }
    }) {
        Div({ classes("min-w-0") }) {
            Div({ classes("flex", "items-center", "gap-2") }) {
                Span({
                    classes("size-3", "shrink-0", "rounded-full", "border")
                    if (selected) {
                        classes("border-emerald-400", "bg-emerald-400")
                    } else {
                        classes("border-slate-600")
                    }
                    ariaHidden()
                })
                Span({ classes("text-sm", "font-semibold", if (selected) "text-emerald-100" else "text-slate-200") }) {
                    Text(title)
                }
            }
            Span({
                classes("mt-1", "block", "text-xs", "leading-relaxed", if (selected) "text-slate-300" else "text-slate-400")
            }) {
                Text(description)
            }
        }
    }
}

private enum class LobbyTimeControlMode { Match, Turn, Unlimited }

private data class LobbyTimeSettings(
    val mode: LobbyTimeControlMode = LobbyTimeControlMode.Match,
    val mainTimeSeconds: Int = 5 * SECONDS_PER_MINUTE,
    val incrementSeconds: Int = 5,
    val turnTimeSeconds: Int = 30,
) {
    val timeControl: TimeControl
        get() = when (mode) {
            LobbyTimeControlMode.Match -> TimeControl.Match(mainTimeSeconds.seconds, incrementSeconds.seconds)
            LobbyTimeControlMode.Turn -> TimeControl.Turn(turnTimeSeconds.seconds)
            LobbyTimeControlMode.Unlimited -> TimeControl.Unlimited
        }
}

@Composable
private fun LobbyTimeControlSettings(settings: LobbyTimeSettings, onChange: (LobbyTimeSettings) -> Unit) {
    when (settings.mode) {
        LobbyTimeControlMode.Match -> Div({
            classes(
                "grid", "h-full", "grid-cols-1", "divide-y", "divide-slate-700/70", "sm:grid-cols-2", "sm:divide-x",
                "sm:divide-y-0",
            )
        }) {
            Div({ classes("flex", "items-center", "justify-center", "sm:px-4") }) {
                DurationControl(
                    "Main time",
                    settings.mainTimeSeconds,
                    stepSeconds = SECONDS_PER_MINUTE,
                    minimumSeconds = 1,
                ) {
                    onChange(settings.copy(mainTimeSeconds = it))
                }
            }
            Div({ classes("flex", "items-center", "justify-center", "sm:px-4") }) {
                DurationControl("Increment", settings.incrementSeconds, stepSeconds = 1, minimumSeconds = 0) {
                    onChange(settings.copy(incrementSeconds = it))
                }
            }
        }
        LobbyTimeControlMode.Turn -> Div({ classes("flex", "h-full", "items-center", "justify-center") }) {
            DurationControl("Turn time", settings.turnTimeSeconds, stepSeconds = 1, minimumSeconds = 1) {
                onChange(settings.copy(turnTimeSeconds = it))
            }
        }
        LobbyTimeControlMode.Unlimited -> Div({
            classes("flex", "h-full", "items-center", "justify-center", "gap-2", "px-4", "text-left")
        }) {
            Span({ classes("grid", "size-8", "shrink-0", "place-items-center", "rounded-lg", "bg-slate-800", "text-slate-400") }) {
                LucideClock(Modifier.ariaHidden().attrsModifier { classes("size-4") })
            }
            Div {
                Span({ classes("block", "text-sm", "font-semibold", "text-slate-200") }) { Text("No timer") }
                Span({ classes("mt-0.5", "block", "text-xs", "text-slate-400") }) {
                    Text("Players can take as long as they need.")
                }
            }
        }
    }
}

private const val SECONDS_PER_MINUTE = 60

private fun formatDuration(seconds: Int): String =
    "${seconds / SECONDS_PER_MINUTE}:${(seconds % SECONDS_PER_MINUTE).toString().padStart(2, '0')}"

private fun parseDuration(value: String): Int? {
    val parts = value.trim().split(':')
    if (parts.size != 2) return null

    val minutes = parts[0].toLongOrNull()?.takeIf { it >= 0 } ?: return null
    val seconds = parts[1].toIntOrNull()?.takeIf { it in 0 until SECONDS_PER_MINUTE } ?: return null
    if (minutes > (Int.MAX_VALUE.toLong() - seconds) / SECONDS_PER_MINUTE) return null

    return (minutes * SECONDS_PER_MINUTE + seconds).toInt()
}

private fun adjustDuration(value: Int, change: Int, minimumSeconds: Int): Int =
    (value.toLong() + change).coerceIn(minimumSeconds.toLong(), Int.MAX_VALUE.toLong()).toInt()

@Composable
private fun DurationControl(
    label: String,
    value: Int,
    stepSeconds: Int,
    minimumSeconds: Int,
    onValueChange: (Int) -> Unit,
) {
    var draft by remember(label) { mutableStateOf(formatDuration(value)) }
    var isEditing by remember(label) { mutableStateOf(false) }
    val parsedValue = parseDuration(draft)
    val validSeconds = parsedValue?.takeIf { it >= minimumSeconds }
    val isValid = validSeconds != null
    val formattedValue = formatDuration(value)

    fun adjustBy(change: Int) {
        val adjusted = adjustDuration(value, change, minimumSeconds)
        draft = formatDuration(adjusted)
        onValueChange(adjusted)
    }

    fun commitDraft() {
        if (validSeconds != null) {
            draft = formatDuration(validSeconds)
            onValueChange(validSeconds)
        } else {
            draft = formattedValue
        }
        isEditing = false
    }

    Div({ classes("relative", "flex", "flex-col", "items-center", "gap-1") }) {
        Span({ classes("text-[10px]", "leading-3", "font-semibold", "uppercase", "tracking-[0.2em]", "text-slate-400") }) {
            Text(label)
        }
        Div({ classes("flex", "items-center", "justify-center", "gap-3") }) {
            DurationStepButton(label, "−", value > minimumSeconds) { adjustBy(-stepSeconds) }
            DurationValueInput(
                label = label,
                formattedValue = formattedValue,
                draft = draft,
                isEditing = isEditing,
                isValid = isValid,
                onEdit = {
                    draft = formattedValue
                    isEditing = true
                },
                onValueChange = { input ->
                    draft = input
                    parseDuration(input)?.takeIf { it >= minimumSeconds }?.let(onValueChange)
                },
                onBlur = { commitDraft() },
            )
            DurationStepButton(label, "+", value < Int.MAX_VALUE) { adjustBy(stepSeconds) }
        }
    }
}

@Composable
private fun DurationValueInput(
    label: String,
    formattedValue: String,
    draft: String,
    isEditing: Boolean,
    isValid: Boolean,
    onEdit: () -> Unit,
    onValueChange: (String) -> Unit,
    onBlur: () -> Unit,
) {
    Div({ classes("h-10", "w-24") }) {
        TextInput(
            value = if (isEditing) draft else formattedValue,
            onValueChange = onValueChange,
            readOnly = !isEditing,
            placeholder = "5:30",
            valid = isValid,
            monospace = true,
            unstyled = true,
            attrs = {
                classes(
                    "h-10", "w-full", "appearance-none", "rounded-lg", "border", "px-2", "text-center", "font-mono", "text-2xl",
                    "leading-7", "font-semibold", "tabular-nums", "text-slate-100", "outline-none", "ring-0", "focus:outline-none",
                    "focus:ring-0", "focus-visible:ring-0",
                )
                if (isEditing) {
                    classes(if (isValid) "border-slate-700" else "border-rose-400/60")
                    classes("bg-slate-950/30")
                    if (!isValid) classes("text-rose-200")
                } else {
                    classes("cursor-text", "border-transparent", "bg-transparent")
                }
                ariaLabel(if (isEditing) "$label in minutes and seconds" else "Edit $label, currently $formattedValue")
                ariaInvalid(isEditing && !isValid)
                if (!isEditing) onClick { onEdit() }
                if (isEditing) onBlur { onBlur() }
            },
        )
    }
}

@Composable
private fun DurationStepButton(label: String, symbol: String, enabled: Boolean, onStep: () -> Unit) {
    Button({
        classes(
            "grid", "size-8", "place-items-center", "rounded-md", "border", "text-lg", "font-semibold",
            "transition-colors", "focus-visible:ring-2", "focus-visible:ring-emerald-400/40",
        )
        colorButtonClasses(Color.Neutral, enabled)
        if (!enabled) disabled()
        ariaLabel("${if (symbol == "+") "Increase" else "Decrease"} $label")
        onClick { onStep() }
    }) {
        Text(symbol)
    }
}
