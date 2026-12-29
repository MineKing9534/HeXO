package de.mineking.hexo.web.pages.sessions

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.varabyte.kobweb.compose.css.ariaLabel
import com.varabyte.kobweb.compose.ui.Modifier
import com.varabyte.kobweb.compose.ui.attrsModifier
import com.varabyte.kobweb.compose.ui.modifiers.ariaHidden
import com.varabyte.kobweb.silk.components.icons.lucide.LucideEye
import com.varabyte.kobweb.silk.components.icons.lucide.LucideEyeOff
import com.varabyte.kobweb.silk.components.icons.lucide.LucideHandshake
import com.varabyte.kobweb.silk.components.icons.lucide.LucideLoaderCircle
import com.varabyte.kobweb.silk.components.icons.lucide.LucideMessageSquareText
import com.varabyte.kobweb.silk.components.icons.lucide.LucideSendHorizontal
import com.varabyte.kobweb.silk.components.icons.lucide.LucideX
import de.mineking.hexo.game.model.game.GameFinishReason
import de.mineking.hexo.game.model.game.GameResult
import de.mineking.hexo.game.model.profile.DEFAULT_PROFILE_AVATAR_URL
import de.mineking.hexo.game.model.profile.ProfileSnapshot
import de.mineking.hexo.game.model.session.SESSION_CHAT_MAX_MESSAGE_LENGTH
import de.mineking.hexo.game.model.session.SessionChatDrawOfferStatus
import de.mineking.hexo.game.model.session.SessionChatMessage
import de.mineking.hexo.game.model.session.SessionChatParticipantType
import de.mineking.hexo.game.model.session.SessionChatSystemEvent
import de.mineking.hexo.web.audio.SoundEffect
import de.mineking.hexo.web.board.BoardActionButton
import de.mineking.hexo.web.board.DrawAction
import de.mineking.hexo.web.board.GamePlayer
import de.mineking.hexo.web.board.JoinedGameController
import de.mineking.hexo.web.board.PlayerName
import de.mineking.hexo.web.components.Color
import de.mineking.hexo.web.components.PlayerYouBadge
import de.mineking.hexo.web.components.controls.ActionButton
import de.mineking.hexo.web.components.controls.ButtonSize
import de.mineking.hexo.web.components.controls.ButtonStyle
import de.mineking.hexo.web.components.controls.Popover
import de.mineking.hexo.web.components.controls.PopoverAlignment
import de.mineking.hexo.web.components.controls.PopoverPlacement
import de.mineking.hexo.web.components.controls.TextInput
import de.mineking.hexo.web.components.navigation.Anchor
import de.mineking.hexo.web.layout.AppRoute
import de.mineking.hexo.web.rememberPrevious
import de.mineking.hexo.web.rememberSoundPlayer
import kotlinx.browser.window
import kotlinx.coroutines.launch
import org.jetbrains.compose.web.attributes.ATarget
import org.jetbrains.compose.web.attributes.ButtonType
import org.jetbrains.compose.web.attributes.disabled
import org.jetbrains.compose.web.attributes.target
import org.jetbrains.compose.web.attributes.type
import org.jetbrains.compose.web.dom.A
import org.jetbrains.compose.web.dom.Div
import org.jetbrains.compose.web.dom.Img
import org.jetbrains.compose.web.dom.P
import org.jetbrains.compose.web.dom.Span
import org.jetbrains.compose.web.dom.Text
import org.w3c.dom.HTMLDivElement
import kotlin.js.Date
import kotlin.time.Instant

@Composable
internal fun SessionChatButton(controller: SessionChatController, gameController: JoinedGameController? = null) {
    val unreadCount = controller.unreadCount
    val previousUnreadCount = rememberPrevious(controller, unreadCount)
    val soundPlayer = rememberSoundPlayer()

    LaunchedEffect(controller, unreadCount) {
        if (previousUnreadCount != null && unreadCount > previousUnreadCount) {
            soundPlayer.play(SoundEffect.ChatMessage)
        }
    }
    Popover(
        label = "Session chat",
        placement = PopoverPlacement.Top,
        alignment = PopoverAlignment.Start,
        boundarySelector = if (window.innerWidth < 768) null else "[data-board-pane]",
        initialFocusSelector = "input:not([readonly])",
        autoDismiss = false,
        popoverAttrs = {
            classes(
                "z-[60]!", "flex", "h-[30rem]", "w-96", "flex-col", "overflow-hidden!", "p-0!", "outline-none",
                "border-slate-700!", "bg-slate-900!", "shadow-2xl!", "backdrop-blur-none!",
            )
        },
        trigger = { open, toggle ->
            ChatToggleButton(open, unreadCount, toggle)
        },
    ) { close ->
        ChatHeader(
            showSpectators = controller.showSpectators,
            onToggleSpectators = { controller.showSpectators = !controller.showSpectators },
            onClose = close,
        )
        ChatMessages(controller)
        if (!controller.isReadOnly) {
            ChatMessageForm(controller, gameController)
        } else {
            P({ classes("shrink-0", "border-t", "border-white/5", "bg-slate-800/40", "px-4", "py-3", "text-xs", "text-slate-400") }) {
                Text("This chat is read-only.")
            }
        }
    }
}

@Composable
private fun ChatToggleButton(open: Boolean, unreadCount: Int, onClick: () -> Unit) {
    val label = if (open) "Close chat" else "Open chat"
    BoardActionButton(
        tooltip = if (unreadCount > 0) "$label ($unreadCount unread)" else label,
        attrs = {
            type(ButtonType.Button)
            classes("relative")
            attr("aria-expanded", open.toString())
            attr("aria-haspopup", "dialog")
        },
        onClick = onClick,
    ) {
        LucideMessageSquareText(Modifier.ariaHidden().attrsModifier { classes("size-4") })
        if (unreadCount > 0) {
            Span({
                classes(
                    "absolute", "-right-1.5", "-bottom-1.5", "inline-flex", "h-4", "min-w-4", "items-center", "justify-center",
                    "rounded-full", "bg-rose-500", "px-1", "text-[10px]", "font-bold", "leading-none", "text-slate-100",
                    "ring-2", "ring-slate-900",
                )
                attr("aria-hidden", "true")
            }) { Text(if (unreadCount > 99) "99+" else unreadCount.toString()) }
        }
    }
}

@Composable
private fun ChatHeader(
    showSpectators: Boolean,
    onToggleSpectators: () -> Unit,
    onClose: () -> Unit,
) {
    Div({
        classes("flex", "shrink-0", "items-center", "gap-3", "border-b", "border-white/5", "bg-slate-800/60", "px-4", "py-2")
    }) {
        Div({ classes("flex", "min-w-0", "flex-1", "items-center", "gap-2", "text-slate-200") }) {
            LucideMessageSquareText(Modifier.ariaHidden().attrsModifier { classes("size-4", "text-slate-400") })
            Span({ classes("font-semibold") }) { Text("Chat") }
        }
        ActionButton(
            tooltip = if (showSpectators) "Hide spectator messages" else "Show spectator messages",
            color = if (showSpectators) Color.Sky else Color.Neutral,
            attrs = {
                onMouseDown { it.preventDefault() }
                type(ButtonType.Button)
                attr("aria-pressed", showSpectators.toString())
                classes("inline-flex", "items-center", "gap-1.5", "rounded-full!")
            },
            onClick = onToggleSpectators,
        ) {
            val icon = Modifier.ariaHidden().attrsModifier { classes("size-3.5") }
            if (showSpectators) LucideEye(icon) else LucideEyeOff(icon)
            Text("Spectators")
        }
        ActionButton(
            tooltip = "Close chat",
            attrs = {
                type(ButtonType.Button)
                classes("border-transparent!", "p-1.5!")
            },
            onClick = onClose,
        ) {
            LucideX(Modifier.ariaHidden().attrsModifier { classes("size-4") })
        }
    }
}

@Composable
private fun ChatMessages(controller: SessionChatController) {
    var element by remember { mutableStateOf<HTMLDivElement?>(null) }
    var followMessages by remember { mutableStateOf(true) }
    LaunchedEffect(controller.lastMessageId, controller.showSpectators, followMessages, element) {
        if (followMessages) {
            element?.let {
                it.scrollTop = it.scrollHeight.toDouble()
                controller.markRead()
            }
        }
    }
    Div({
        classes("min-h-0", "min-w-0", "flex-1", "space-y-3", "overflow-y-auto", "p-4", "select-text")
        attr("role", "log")
        attr("aria-label", "Session messages")
        attr("aria-live", "polite")
        attr("aria-relevant", "additions")
        onScroll {
            element?.let {
                followMessages = it.scrollHeight - it.scrollTop - it.clientHeight < 48
                if (followMessages) controller.markRead()
            }
        }
        ref {
            element = it
            onDispose { element = null }
        }
    }) {
        if (controller.isEmpty) {
            Div({ classes("flex", "h-full", "flex-col", "items-center", "justify-center", "gap-2", "text-center") }) {
                LucideMessageSquareText(Modifier.ariaHidden().attrsModifier { classes("mb-1", "size-8", "text-slate-600") })
                P({ classes("text-sm", "font-medium", "text-slate-300") }) {
                    Text(if (controller.showSpectators) "No messages yet" else "No player messages yet")
                }
                P({ classes("text-xs", "text-slate-500") }) {
                    Text(if (controller.showSpectators) "Messages from this session appear here." else "Spectator messages are hidden.")
                }
            }
        }
        controller.timelineItems.forEach { item ->
            key(item.key) {
                when (item) {
                    is SessionChatTimelineItem.TextGroup -> ChatMessageGroup(item.group, item.isYou)
                    is SessionChatTimelineItem.System -> when (val event = item.message.event) {
                        is SessionChatSystemEvent.DrawOffer -> ChatDrawNotice(item.message, event, controller)
                        is SessionChatSystemEvent.GameEnded -> ChatGameEnded(event)
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatMessageGroup(messages: List<SessionChatMessage.Text>, isYou: Boolean) {
    val message = messages.first()
    val profile = message.author.profile
    val player = (message.author.type as? SessionChatParticipantType.Player)?.let {
        GamePlayer(profile.displayName, it.player.color)
    }
    ChatMessageLayout(profile, player, isYou, message.timestamp, dimmed = message.author.type is SessionChatParticipantType.Spectator) {
        Div({ classes("space-y-0.5") }) {
            messages.forEach { entry ->
                key(entry.id) {
                    P({ classes("whitespace-pre-wrap", "wrap-anywhere", "text-slate-300") }) { Text(entry.content) }
                }
            }
        }
    }
}

@Composable
private fun ChatMessageLayout(
    profile: ProfileSnapshot,
    player: GamePlayer?,
    isYou: Boolean,
    timestamp: Instant,
    dimmed: Boolean = false,
    content: @Composable () -> Unit,
) {
    Div({
        classes("flex", "min-w-0", "items-start", "gap-3", "text-sm")
        if (dimmed) classes("opacity-60")
    }) {
        Img(profile.avatarUrl ?: DEFAULT_PROFILE_AVATAR_URL, "") {
            classes("size-9", "shrink-0", "rounded-full", "object-cover")
        }
        Div({ classes("min-w-0", "flex-1") }) {
            Div({ classes("flex", "flex-wrap", "items-baseline", "gap-x-2") }) {
                val profileId = profile.reference?.id
                if (profileId != null) {
                    Anchor(AppRoute.Profile(profileId), { classes("hover:underline") }) {
                        if (player != null) {
                            PlayerName(player, colorAfter = true) { classes("font-semibold", "text-slate-100") }
                        } else {
                            Span({ classes("font-semibold", "text-slate-100", "wrap-anywhere") }) { Text(profile.displayName) }
                        }
                    }
                } else if (player != null) {
                    PlayerName(player, colorAfter = true) { classes("font-semibold", "text-slate-100") }
                } else {
                    Span({ classes("font-semibold", "text-slate-100", "wrap-anywhere") }) { Text(profile.displayName) }
                }
                if (isYou) PlayerYouBadge()
                Span({ classes("text-[10px]", "text-slate-400") }) {
                    Text(Date(timestamp.toEpochMilliseconds().toDouble()).toLocaleTimeString())
                }
            }
            content()
        }
    }
}

@Composable
private fun ChatDrawNotice(
    message: SessionChatMessage.System,
    notice: SessionChatSystemEvent.DrawOffer,
    controller: SessionChatController,
) {
    val scope = rememberCoroutineScope()
    val enabled = controller.canRespondToDraw(message) && !controller.isResolvingDraw(message)
    val profile = notice.offeringPlayer.profile
    ChatMessageLayout(
        profile = profile,
        player = GamePlayer(profile.displayName, notice.offeringPlayer.color),
        isYou = controller.isYou(message),
        timestamp = message.timestamp,
    ) {
        Div({ classes("mt-2", "rounded-lg", "border", "border-white/10", "bg-slate-800/70", "p-3") }) {
            Div({ classes("text-sm", "font-medium", "text-slate-100") }) {
                Text(
                    when (notice.status) {
                        SessionChatDrawOfferStatus.Pending -> "Draw offered"
                        SessionChatDrawOfferStatus.Accepted -> "Draw offer accepted"
                        SessionChatDrawOfferStatus.Declined -> "Draw offer declined"
                        SessionChatDrawOfferStatus.Cancelled -> "Draw offer cancelled"
                        SessionChatDrawOfferStatus.Ended -> "Draw offer ended"
                    },
                )
            }
            Div({ classes("mt-1", "text-xs", "text-slate-400") }) {
                Text(notice.status.description(enabled))
            }
            Div({ classes("mt-3", "grid", "w-full", "grid-cols-2", "gap-2") }) {
                ActionButton(
                    tooltip = "Accept draw",
                    color = Color.Emerald,
                    style = ButtonStyle.Solid,
                    enabled = enabled,
                    attrs = {
                        classes(
                            "w-full", "justify-center", "py-1.5!", "border-emerald-400/70!", "bg-emerald-400!",
                            "not-disabled:hover:bg-emerald-300!",
                        )
                    },
                    onClick = { scope.launch { controller.respondToDraw(message, accept = true) } },
                ) { Text("Accept") }
                ActionButton(
                    tooltip = "Decline draw",
                    color = Color.Rose,
                    style = ButtonStyle.Solid,
                    enabled = enabled,
                    attrs = { classes("w-full", "justify-center", "py-1.5!") },
                    onClick = { scope.launch { controller.respondToDraw(message, accept = false) } },
                ) { Text("Decline") }
            }
            controller.drawError(message)?.let { text ->
                P({ classes("mt-2", "text-xs", "text-rose-300") }) { Text(text) }
            }
        }
    }
}

private fun SessionChatDrawOfferStatus.description(canRespond: Boolean): String = when (this) {
    SessionChatDrawOfferStatus.Pending -> if (canRespond) {
        "Choose whether to accept or decline."
    } else {
        "Waiting for the other player to respond."
    }
    SessionChatDrawOfferStatus.Accepted -> "The game ended in a draw."
    SessionChatDrawOfferStatus.Declined -> "You can make another offer after the seven-turn cooldown."
    SessionChatDrawOfferStatus.Cancelled -> "The offer was withdrawn after a move."
    SessionChatDrawOfferStatus.Ended -> "The offer ended with the game."
}

@Composable
private fun ChatGameEnded(event: SessionChatSystemEvent.GameEnded) {
    Div({ classes("flex", "items-center", "gap-3", "py-2") }) {
        Div({
            classes("h-px", "flex-1", "bg-slate-700")
            attr("role", "separator")
        }) {}
        Span({ classes("shrink-0", "text-xs", "text-slate-400") }) {
            val game = event.game
            if (game.result.reason !is GameFinishReason.Aborted) {
                A(AppRoute.FinishedGame(game.id).href, {
                    target(ATarget.Blank)
                    attr("rel", "noopener noreferrer")
                    classes("text-inherit", "no-underline")
                }) { ChatGameEndedLabel(game.result) }
            } else {
                ChatGameEndedLabel(game.result)
            }
        }
        Div({
            classes("h-px", "flex-1", "bg-slate-700")
            attr("role", "separator")
        }) {}
    }
}

@Composable
private fun ChatGameEndedLabel(result: GameResult) {
    val winner = result.winner
    when {
        winner != null -> {
            PlayerName(GamePlayer(winner.profile.displayName, winner.color)) {
                classes("font-semibold", "text-slate-200")
            }
            Text(" won")
        }
        result.reason == GameFinishReason.DrawAgreement -> Text("Draw agreed")
        result.reason is GameFinishReason.Aborted -> Text("Game aborted")
        result.reason == GameFinishReason.Terminated -> Text("Game ended")
        result.reason == GameFinishReason.Abandoned -> Text("Game abandoned")
        else -> Text("Game ended")
    }
    if (winner != null && result.reason == GameFinishReason.Abandoned) {
        Text(" · Game abandoned")
    }
}

@Composable
private fun ChatSendButton(controller: SessionChatController, onSend: () -> Unit) {
    ActionButton(
        tooltip = if (controller.sending) "Sending message…" else "Send message",
        style = ButtonStyle.Solid,
        color = Color.Sky,
        enabled = controller.isValid,
        attrs = {
            onMouseDown { it.preventDefault() }
            type(ButtonType.Button)
            attr("aria-busy", controller.sending.toString())
            classes("p-1.5!")
        },
        onClick = onSend,
    ) {
        if (controller.sending) {
            LucideLoaderCircle(Modifier.ariaHidden().attrsModifier { classes("size-4", "animate-spin") })
        } else {
            LucideSendHorizontal(Modifier.ariaHidden().attrsModifier { classes("size-4") })
        }
    }
}

@Composable
private fun DrawOfferButton(controller: JoinedGameController) {
    val state = controller.state
    val action = state.drawAction ?: return
    val pending = action == DrawAction.Pending
    ActionButton(
        tooltip = when {
            pending -> "Your draw offer is pending"
            !state.canRequestDraw -> "You can offer another draw after the cooldown"
            else -> "Offer a draw"
        },
        size = ButtonSize.Small,
        color = if (pending) Color.Neutral else Color.Sky,
        style = ButtonStyle.Solid,
        enabled = !pending && !state.pending && state.canRequestDraw,
        attrs = {
            onMouseDown { it.preventDefault() }
            type(ButtonType.Button)
            classes("p-1.5!")
        },
        onClick = controller::offerDraw,
    ) {
        LucideHandshake(Modifier.ariaHidden().attrsModifier { classes("size-3.5") })
    }
}

@Composable
private fun ChatMessageForm(controller: SessionChatController, gameController: JoinedGameController?) {
    val scope = rememberCoroutineScope()
    Div({ classes("flex", "shrink-0", "flex-col", "gap-2", "p-3") }) {
        Div({
            classes(
                "flex", "items-center", "gap-2", "rounded-xl", "border", "border-slate-700/70", "bg-slate-800",
                "px-2", "py-1", "transition-colors", "focus-within:border-slate-500",
            )
        }) {
            TextInput(
                value = controller.draft,
                onValueChange = { controller.draft = it },
                placeholder = if (controller.enabled) "Write a message…" else "Chat is unavailable",
                readOnly = !controller.enabled,
                attrs = {
                    classes("min-w-0", "flex-1", "border-0!", "bg-transparent!", "p-1!")
                    if (!controller.enabled) disabled()
                    ariaLabel("Chat message")
                    attr("maxlength", SESSION_CHAT_MAX_MESSAGE_LENGTH.toString())
                    onKeyDown { event ->
                        if (event.key == "Enter" && event.nativeEvent.asDynamic().isComposing != true) {
                            event.preventDefault()
                            if (controller.isValid) scope.launch { controller.send() }
                        }
                    }
                },
            )
            gameController?.let { DrawOfferButton(it) }
            ChatSendButton(controller) { scope.launch { controller.send() } }
        }
        controller.error?.let { error ->
            P({
                classes("text-xs", "text-rose-300")
                attr("role", "alert")
            }) { Text(error) }
        }
    }
}
