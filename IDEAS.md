# Ideas and known gaps

Things we've decided are worth doing, but not yet.

## Bot choices between options

**Problem.** An option (Steward's "+2 Cards / +$2 / trash 2") is only a string. `SimpleBot` guesses
from the wording ("Gold" beats "+$" beats "+Cards"…) and refuses yes/no questions that start
with "Trash". Card code matches answers by index (`0 -> …`, `else -> …`), which breaks silently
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

**Later, maybe:** lookahead (copy the game, try each option, score the result). `Game` is the
single root with no back-references, so copying it is feasible. Only worth it for a strong bot.

## Rules gaps

- **Reactions can be revealed once per Attack.** The rules arguably allow revealing Diplomat
  again if your hand is still 5+ afterwards. Revisit when more Reactions arrive.
- **`gain` should probably return a `Tracked` handle.** Replace puts the gained card on the deck
  by its current position. Once on-gain triggers exist (Watchtower, Trader), the card may have
  moved, and Stop-Moving says Replace should then leave it alone.
- **Cost changes are clamped to $0 once, after all of them apply** (`Game.costOf`). Revisit if
  anything ever raises costs after a reduction.
- **Cost and value changes only last a turn** (`Turn.changeCostsThisTurn`). Effects that last
  longer (Highway while in play, Envious until your next turn) need a modifier registry with
  lifetimes.
