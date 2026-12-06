# Ideas

Things we've decided are worth doing, but not yet. Rules corner cases live in
[CORNER_CASES.md](CORNER_CASES.md).

## Bot choices between options

**Problem.** An option (Steward's "+2 Cards / +$2 / trash 2") is only a string. `SimpleBot` guesses
from the wording ("Gold" beats "+$" beats "+Cards"…) and refuses yes/no questions that start
with "Trash". Native Village's choice is matched by its exact wording. Card code matches answers by index (`0 -> …`, `else -> …`), which breaks silently
if options are reordered.

**Plan, in this order:**

1. **Typed choices in card code.** Cards choose between enum values, not strings:

   ```kotlin
   enum class StewardChoice { CARDS, COINS, TRASH }

   when (choose("Choose one", StewardChoice.entries)) {
       StewardChoice.CARDS -> plusCards(2)
       StewardChoice.COINS -> plusCoins(2)
       StewardChoice.TRASH -> …
   }
   ```

   The `when` is exhaustive, so there are no index-based branches. The `Decider` still answers
   with an index. A generic `choose<T>` on `PlayerScope` turns that index back into the typed value.

2. **Options describe what they do.** Each option declares its outcomes in Dominion's own terms,
   the way `Purpose` describes card choices:

   ```kotlin
   sealed interface Outcome {
       data class Gets(val bonus: Bonus, val amount: Int) : Outcome  // reuses Bonus
       data class Gains(val card: CardDef) : Outcome
       data class TrashesFromHand(val count: Int) : Outcome
       data class DiscardsFromHand(val count: Int) : Outcome
       data object TrashesThis : Outcome                              // Mining Village
       data object Unaffected : Outcome                               // revealing Moat
   }
   ```

   - The bot values outcomes in game terms: $ at price breakpoints, cards drawn vs. actions
     left, trashing vs. junk in hand. Yes/no becomes two options with outcomes, which removes
     the "starts with Trash" hack.
   - Labels can be generated from outcomes ("+2 Cards"), like `CardDef.types` is derived from
     interfaces, so the text and the data can't disagree. Odd options can still give their own label.

3. **Per-card overrides in the bot** for choices outcomes can't capture: Wishing Well's name,
   Secret Passage's depth, which card Courtier reveals. Strong Dominion simulators are mostly
   per-card rules like these.

**Started:** card choices can carry `ThenGain` (game/Decider.kt), saying what a trashed card turns
into (Remodel +2, Upgrade exactly +1, Mine +3 Treasure). The bot values each trade by buy
priority: the best gain minus what the card is worth keeping. Against Big Money in kingdoms with
Remodel, Replace and Upgrade, SimpleBot went from 44 to 68 wins out of 200. Known weakness:
an Action the bot wouldn't buy again (it has two) is worth 0 to keep, so it happily remodels
its own Remodels and Upgrades into Gold. A real "worth keeping" score would fix that.

Meanwhile `SimpleBuyRules.avoids` lists cards it plays badly and never buys (Lurker, Wishing Well,
Treasure Map, Lookout). Some first-edition Seaside choices are matched by their wording, as
Native Village's is: Embargo always goes on the Curse pile, Pirate Ship raids until the mat
has 3 tokens, Pearl Diver moves only an Action or a non-Copper Treasure to the top, and Navigator
never discards (option 0 by default). SimpleBuyRules never buys cards under $3, so it never buys
Embargo or Pearl Diver at all. Neither buy rule buys a kingdom Victory card that isn't an Action
(Gardens, Duke, Farm, Tunnel), so the bots only use Tunnel's Gold if they're handed one
(Masquerade). Lookout is the forced-trash problem: with no junk among the 3 cards it
looks at, the bot trashes the cheapest, and in one test game both bots trashed their decks down
to a few cards and the game never ended.
A safety net for decks like that: both buy rules want Copper (at the lowest priority) while the
deck's Treasures make under $3 in all (`needsCopper`), so a bot that lost its money can rebuild.
Each step above should let entries come off that list.

**Later, maybe:** lookahead (copy the game, try each option, score the result). `Game` is the
single root with no back-references, so copying it is feasible. Only worth it for a strong bot.

## Rules corner cases

Rules interactions we handle or expect to meet are in [CORNER_CASES.md](CORNER_CASES.md).

## Trigger windows

`Game.respondTo` (game/Triggers.kt) handles eight occurrences: an Attack being played, a card
having been played (after-play), a card being gained, trashed or discarded, a turn starting, a
Buy phase ending (Treasury) and a turn ending. Next use: when-buy. Each is a new `Occurrence`
case plus an `on…` method on `Trigger`, and the compiler will point at the `when`s that need to
handle it.

**One route per verb.** Gaining, trashing and discarding each have one implementation, in
`PlayerScope` (`gain`, `trash`/`trashAll`, `discard`/`discardAll`): it moves the cards, then
raises the occurrences and opens the window. Everything else that gains, trashes or discards
(`Play.trashThis`, `trashFromDeck`, `discardFromDeck`, Clean-up, Watchtower) calls those.
`Game`'s own `gain`, `trash` and `discard` only move cards, and are marked `@BypassesTriggers`,
a Kotlin opt-in requirement: calling one without `@OptIn` is a compile error, so card code can't
skip the window by accident. (`internal` can't do that: cards and engine are one module.) Tests
opt in, in build.gradle.kts, to arrange scenarios. `Game.move` refuses the trash as a destination
and the gain, trash and discard reasons. When-buy will be the fourth route, in `Turn.buyPhase`.

**Batches.** Cards one effect trashes or discards together all move first, then one window
opens for all of them (`respondTo(List<Occurrence>)`), with one occurrence per card. So an
ability that each card sets off ("when you trash a card": Priest) resolves once per card, and
the player orders all the abilities together. Gains are never batched: each has its own window.

Not yet an occurrence: when-buy. Buying calls `Turn.whenBuying` between the purchase and the
gain, which gives Embargo tokens' Curses. When a card with a when-buy ability arrives (Haggler,
Hoard), that becomes an `Occurrence`, and the tokens become responses; `Response.source` is a
card today, so a token will need some other way to be shown and picked.

Any card with an ability that responds implements `Trigger` (card/CardDef.kt), which has one
method per kind of occurrence (`onAttackPlayed`, `onCardGained`), each returning `null` by
default. A card overrides the ones it cares about and returns the one response it offers right
now, or `null`; it decides whose occurrence and where it has to be. The window asks each player's
hand and play area, plus the occurrence's `subjects` (the gained card, for "when you gain this").
`AttackReaction` and `GainReaction` are shortcuts that write the method for "reveal from your
hand" Reactions.

The call stack is the stack of what's being resolved. If something needs to *ask* what's being
resolved (the console showing "reacting to Bot's Militia", a card checking whether an Attack is
underway), add a `game.resolving` stack that `respondTo` pushes and pops with try/finally.

### Triggers that aren't Reactions

A card that enters play *while an occurrence is still being resolved* can trigger on that same
occurrence (Innovation + Livery; see CORNER_CASES.md, "Triggers").

The window already re-checks what each player could do on every pass, so this mostly falls out.
Done: cards in play (Royal Seal) and the occurrence's own card (Border Village) as sources,
once-per-occurrence triggers, mandatory triggers, and the player choosing the order. Still needed:

- **More sources of responses**: abilities set up for the turn (Livery, Haggler), and
  later Projects, Landmarks, States and so on. These aren't cards in a zone, so the window will
  need a list of registered triggers to ask as well (the turn's, the game's). Started:
  `Game.laterAbilities` holds what Durations set up for the start of their owner's next turn,
  and the window asks it at `Occurrence.TurnStarting`. `LaterAbility` is a sealed class whose
  subclasses say *when*: `StartOfTurnAbility` (Caravan), `EndOfBuyPhaseAbility` (Treasury,
  dropped at Clean-up if it never happened) and `AfterTurnAbility` (Outpost, asked at
  `Occurrence.TurnEnded`). "The next time…" Durations will be another subclass.
- **Ongoing abilities split *how long* from *what*.** Card code says the lifetime once, as a
  block, and the abilities inside it: `untilNextTurn { protectFromAttacks() }` (Lighthouse),
  `untilNextTurn { whenGains(right) { draw(1) } }` (Monkey), `thisTurn { afterPlays(…) }`
  (Merchant), `whileRemains(gained) { whenGains(…, doneBy = victim) { gain(Curse) } }`
  (Blockade: while the gained card stays set aside, through `LaterAbility.alsoRequire`). The block's receiver, `OngoingScope`, offers only abilities; each is an
  `OngoingAbility` subclass carrying a `Lifetime`. `AttackProtection` just exists, while
  `WhenGainsAbility` and `AfterPlaysAbility` answer `responseTo(occurrence, resolver)`. The
  window asks every player for them, since the one resolving isn't always the owner (Corsair's
  victim). A `Response` has an `ability` key for once-per-occurrence, so Throne Room + Monkey's
  two abilities both fire. Copies of one card's abilities resolve without asking the order when
  it can't matter (`Response.orderCantMatter`): ongoing abilities, and later ones that don't
  keep their card in play (two Treasuries). Two Outposts still ask.
  Triggered abilities are always mandatory: "you may" is a question inside the effect, and
  "once" is the effect ending its own ability (`TriggerScope.endThisAbility`), before doing
  anything else. Sailor does both; "the next time" Durations (Cage, Search) will end theirs too.
- **Any player can play a card on any turn** (Pirate). `Turn.play(card, by = …)` puts it in that
  player's play area, and the `Play`'s player is theirs, not the turn's. `PlayerScope.playNow`
  is the card-side way in. The turn keeps who played what (`Turn.playedBy`, `Play.playedThisTurn`),
  and `Turn.giveBonus` ignores +Actions, +Buys and +$ from another player's card. Still open:
  the counters a `Play` shows (`actions`, `coins`) are the turn's, not its player's.
  Next lifetimes: while in play (Royal Seal, Hoard), rest of the game (Champion), and next
  ongoing triggers: when-trash (Priest: the occurrence exists, so it needs a `whenTrashes` in
  `OngoingScope`), when-buy. The cost, coin-value and bonus changes on `Turn`
  (Bridge, Coppersmith, Snowy Village) are this-turn effects too, and could move into
  `thisTurn { }` when something needs them to last longer.
- **Card code asks types through `CardQueries`** (`gained.isAction`, `card.isDuration`), member
  extensions that `PlayerScope` and `OngoingScope` implement. Today they read the printed types;
  when something changes types while it lasts (Inheritance), `CardQueries.isType` is the one
  place that has to ask the game instead. Engine, bot and console code still call
  `def.isType` directly, and would need moving over then too. `def is Treasure` stays for using
  a Treasure's members (`coinValue`).
- **`@CardCode` (a `@DslMarker`) marks the card scopes**: inside nested blocks (an `attack { }`,
  an `untilNextTurn { }`), unqualified names reach only the innermost scope. Using an outer one
  takes a label, `this@effect`, so `player` can't silently mean the attacker instead of the
  victim. No existing card had to change when it was added.
- **Staying in play** is decided by asking what keeps each card there: its own pending later
  abilities (a Duration), or an `InPlayHold`. Throne-rooms add holds themselves through
  `Play.playAsThroneRoom`, which also makes their replays' abilities depend on them. Cards that
  stay for the rest of the game (Champion, Hireling) will be holds that always last.
- **Turns are kept** (`Game.lastTurnOf`), and each records who gained what in which phase
  (`Turn.gainedBy`, `Play.gainedThisTurn`), for Smugglers and Treasury. `Turn.phase` says
  which phase it is.
- **Facts about the occurrence are fixed when it happens.** Livery checks the gained card's cost
  at the time of the gain, even if the cost changes before Livery resolves. But "when X, if Y"
  checks Y when resolving.
- **After-play is an occurrence** (`Occurrence.CardPlayed`), and Merchant is a this-turn
  ability on it, so `Turn.afterEachPlay` is gone. Since the window asks again after every
  response, a Merchant played while a Silver's after-play abilities are resolving would still
  see that Silver, as the rules say. Nothing can do that yet, so it's untested.
