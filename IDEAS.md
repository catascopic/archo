# Ideas

Things we've decided are worth doing, but not yet. Rules corner cases live in
[CORNER_CASES.md](CORNER_CASES.md).

## Bot choices between options

**Problem.** An option (Steward's "+2 Cards / +$2 / trash 2") says nothing about what it does.
`HeuristicBot` guesses from the wording ("Gold" beats "+$" beats "+Cards"…) and refuses yes/no
questions that start with "Trash".

**Plan, in this order:**

1. **Typed choices in card code. Done.** Each card with options has its own nested
   `enum class Choice` (`Steward.Choice.CARDS`), and `PlayerScope.choose` / `chooseSeveral`
   return the chosen value, so the card's `when` is exhaustive and nothing is matched by index
   or wording. Cards and Supply piles can be options too (Embargo). The `Decider`
   gets an `OptionChoice`: each option's label and value, and a `subject` card (Crystal Ball's
   top card). It still answers with an index. `HeuristicBot` compares values for the cards it knows
   (Crystal Ball, Pearl Diver, Native Village, Pirate Ship, Embargo); the rest still go by wording.
   An enum's wording is its `label`, through the `Labeled` interface, not its `toString()`, which
   stays the constant's name for debugging; values that aren't `Labeled` are shown by `toString()`.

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
     `Labeled` is where a generated label would go.

3. **Per-card overrides in the bot** for choices outcomes can't capture: Secret Passage's depth, which card Courtier reveals. Strong Dominion simulators are mostly
   per-card rules like these.

**Started:** card choices can carry `GainLimit` (game/Decider.kt), saying what a trashed card turns
into (Remodel +2, Upgrade exactly +1, Mine +3 Treasure). The bot values each trade by buy
priority: the best gain minus what the card is worth keeping. Against Big Money in kingdoms with
Remodel, Replace and Upgrade, HeuristicBot went from 44 to 68 wins out of 200. Known weakness:
an Action the bot wouldn't buy again (it has two) is worth 0 to keep, so it happily remodels
its own Remodels and Upgrades into Gold. A real "worth keeping" score would fix that.

**Prompts worded from the choice (started).** A `CardSpec` (game/CardSpec.kt) says which cards a
choice allows as data, a head noun and qualifiers (`TreasureCard except Copper`, `AnyCard costing
upTo(4)`, `named(Copper)`, `.where("words") { test }` for the rest), and both tests a card and
describes it. `choicePrompt` words a whole prompt from the `Purpose` (the verb, and "onto your
deck"), the numbers ("up to 4", "any number of", "You may"), the spec, the zone ("from your
hand"), and a card's own `suffix` ("for +1 Action", Hamlet). `PlayerScope.chooseCard(s)`, `gainCard`,
`trashFromHand` and `putOnDeckFromHand` take a spec. `GainLimit` holds a spec for what it gains
(`gains`, or `gainsFor` when that depends on the card given up, as Locusts' will), so the gain's
prompt and filter come from one value too, and a bot can see what it allows.
Every set is converted where it fits. Where the cards are comes from what they're chosen from:
a zone (the hand, the discard pile, the trash), or the Supply's top cards (`SupplyTopCards`, a
list that knows it's the Supply), so Lurker's "from the Supply" isn't written by the card. A
choice can also name where the cards are when nothing else says it (`source`), and use another
verb than its purpose's (`verb = "Reveal"`, Mint, whose purpose is the gain). Cards being revealed or looked at are named
by their zone: "a Treasure other than Copper you revealed" (Bandit), "a card you're looking at"
(Lookout, Sentry). Another player's zones are named by whose they are, "from Bob's hand", "Bob
revealed"; and a choice made for another player (`DISCARD_FOR_OPPONENT`, `TRASH_FOR_OPPONENT`)
says who'll do it, from the zone's owner: "Choose a Treasure Bob revealed for Bob to trash"
(Thief, Pirate Ship, Noble Brigand's `named(Silver) or named(Gold)`), "Choose a card from Bob's
hand for Bob to discard" (Pillage, Advisor). Prompts that aren't a filtered pick keep their own
words where the card has something to say: ones naming a player (Pirate, Swindler, Spy's yes or
no), what a looked-at card is
(Crystal Ball), Secret Passage's "anywhere in your deck", and Ambassador's, whose "can be
returned" is a rule rather than words. Otherwise the prompt is generated, and a card gives its own
words only to say something the generated one can't. The log printed just above each question
says which card is asking, so a prompt needn't repeat the card's text: the player knows the card.
So no "for +$3" (Moneylender), "twice" (Throne Room) or "to gain a copy of it" (Mint). A card
keeps its own words where the question needs them: two questions in a row that would read the
same (Hamlet's "for +1 Action" and "for +1 Buy"), who it's about (Masquerade's "to Bob"), a
question about another player's card (Vault's "to draw a card", Young Witch's Bane, Mountebank),
and where a card goes when that's the point (Island's mat).
 - `choose(options)` asks "Choose one" (a card's modes, in its `Choice` enum, whose labels are the
   card's words, kept out of the effect); `chooseSeveral(options, 2)` asks "Choose two".
 - `mayDo(purpose, card)` asks "Trash Mining Village?", "Play Village?", "Put Treasury onto your
   deck?", worded by `yesNoPrompt` from the purpose's verb (`phrasing`, as `choicePrompt` uses).
   Watchtower ("Trash Silver?", or else onto the deck) and Loan ("Trash Copper?", or else
   discarded) are these, where they were a one-card `chooseCard` with "(Enter puts it onto your
   deck instead)".
 - `putOnDeckInOrder(cards)` asks "Put them onto your deck in any order".
 - `spendAnyCoffers` asks "Spend how many Coffers?", an amount from 0 to 3 (see below). The
   card gives what each number leads to, as data (Butcher: `{ GainLimit(+it) }`), which is the
   question's `meaning`, so a bot judges the numbers by the gain they allow, with nothing Butcher's.
 - "How many?" and "how much?" questions are asked as a limit and answered with an amount, not as a
   list of every amount to pick one of by index:
   - `AmountChoice` (`Decider.chooseAmount`): a number in a `range`, or with `canPass`, null to pass
     (a bid, where passing isn't bidding 0). How many Coffers Butcher spends, how much Debt to pay
     off, a bid. Its `meaning` is what each number means to a bot, as an option's value is: a
     `GainLimit` (Butcher), a `DebtPayment`, a `BidOption`.
   - `PaymentChoice` (`Decider.choosePayment`): an amount of $ and Potions, a `Cost`, up to `most` in
     each (how much to overpay). As a list it was every $ amount once for each number of Potions,
     which every reader turned back into a range ("$0 to $3P"); the bot works out the amounts it
     wants from `most` (Stonemason's exact costs).
   Each checks an answer with `allows`, which the engine, the remote replies and the test scripts
   (`amount(2)`, `pass()`, `pay(Cost(2))`) all use. The consoles read the amount typed ("2", "$2",
   "1P", "P"; Enter is none, or passing) rather than numbering a list, where "2" meaning "$1" was a
   trap.
 - Card code still gives what a choice pays for itself, after the choice: Baron's
   `val estate = discard(named(Estate), from = hand, optional = true, suffix = "for +$4 …")`, then
   `if (estate != null) plusCoins(4) else gain(Estate)`. We tried a `Payoff` value instead
   (`payoff = Payoff.coins(4)`), said once, which worded the prompt, told the bot what the choice
   was for, and was given by the engine. It went: the explicit form reads more like the card, and
   the payoff existed mostly for the bots. Card knowledge for bots belongs in the bots, as a
   guide to each card some day ("Baron: play it only with an Estate in hand"; "Plaza: discard a
   Copper"), not in the engine's choices.
 - Every choice of cards is one value, a `CardPick`: which cards, how many, what for, and the
   prompt's words. The verbs (`trash`, `discard`, `putOnDeck`, `reveal`, `discardFromHand`) and
   `chooseCard(s)` each build one from their parameters and hand it to `chooseCards(pick)`, the one
   place a card choice is asked. Before, the parameters went down through `chooseCard` and two more
   `chooseCards`, each listing them all again. Card code is unchanged: building the pick in card
   code (`pick(named(Estate), from = hand).discard()`) would remove the verbs' parameter lists too,
   but every choice would read a little worse.
 - Zones say how they read: `Zone.describe(whose)` is "your hand", "their Tavern mat", "the
   trash", and `describe(game, viewer)` picks "your" or "Bob's" for a player reading it. Play
   reads as "play" and a Supply pile as "the Supply". Prompts ("from your hand", "onto your deck"),
   the log (which says "their", having just named the player) and the status ("Bob's Tavern mat")
   all word zones this way, and each adds its own preposition. Which zones a prompt names at all
   is still the prompt's choice (`sourceOf`): the hand, the discard pile and the trash, plus
   cards you revealed or are looking at, which read as "you revealed" rather than as a zone.

**Money symbols are the console's (done).** Everything writes amounts the plain-text Dominion
way, "+$3" and "$4P": card code, prompts, card summaries, the log, tests. The console rewrites
them as it prints (`cli/Symbols.kt`): `--symbols emoji` turns "+$3" into "+3🪙" and "$4P" into
"4🪙🧪", with one regular expression, `\$(\d*)(P*)`; a bare "$" ("+$ equal to its cost") is just
the coin. Debt in a cost ("8D", the "3D" of "$4 3D") is its number and a stop sign, "8🛑", the
emoji most like the Debt token, with a second one, `\b(\d+)D\b`, which leaves "4 Debt" alone. So no code that makes text needs a formatting helper, and another client (a web page)
would make the same substitution with its own icons. A test checks that every card summary renders
with no `$` left. For the emoji to show on Windows, output must be UTF-8 and the console must read
it as such: `Main` sets UTF-8 output in emoji mode, and the generated `dominion.bat` runs
`chcp 65001` first (a `doLast` on `startScripts` in build.gradle.kts). `gradlew run` doesn't use
the .bat, so there the terminal needs `chcp 65001` by hand.

**Costs are numbers on the wire (protocol 17).** The one place the text above stops: a cost
sent to a client (`CardInfo`, `OfferedCard`, `OfferedEvent`, `PileInfo`, and what a `bought` event
overpaid) is `CostInfo(coins, potions, debt)`, and none for a Landmark, so a client shows it as it
likes (the Python client's `Screen.cost`) and never reads "$4P" back.

**Amounts in text are tokens on the wire (protocol 18).** The engine still writes "+$3", "$4P" and
"8D" (the console, the log files and the tests read text), but text sent to a client goes through
`markup` (`remote/Markup.kt`) once, on its way out: `{$3}` for $ (`{$}` bare), one `{P}` for each
Potion, `{D8}` for Debt, so "$4 3D" is `{$4} {D3}`. That covers card summaries, prompts, option
labels, an `optionsChosen` event's options, notes, tokens, what's in effect, rejection reasons and
the result's lines. It is idempotent, and a client shows a token it doesn't know as it is. The
Python client's `Screen.render` replaces tokens with its symbols (`$3` or `3🪙`, `P` or `🧪`, `8D`
or `8🛑`) and nothing else, so it no longer guesses amounts from text, and its own text (the
help, `written_payment`) writes tokens too; the events it words itself use `Screen.coins`.
Still plain: the Kotlin console's output and the server's pre-game kingdom lines, which
`cli/Symbols.kt` rewrites as before. A client with its own look makes its own icons for the tokens.

**Cards have slugs (protocol 20; no message sends them since 21, see the encyclopedia below: `slugOf` stays for
the rule, and a client makes its own).** `slugOf` (`remote/Slugs.kt`) makes a plain key from a name,
`council_room`, `kings_castle`, `ill_gotten_gains`, for a client to keep art or its own text by. Each
`CardInfo` (cards, piles, Events, Landmarks) has one, and so do `SeenCard`, `OfferedCard` and
`OfferedEvent`. It's the field `slug`, not `id`, since a card's `id` is its number in the game. A test
checks that no two names share one. Replies still name a card by its game id, and the log's events
by name, which a client maps through the welcome. A card renamed by an erratum would change its
slug, so it would keep its old name for `slugOf` if that ever happens.

**The encyclopedia (`client/dominion/encyclopedia.json`, moved there from `data/` so the client package is all a player needs).** Every card, Event and Landmark in one file a client reads
itself, so the server needn't send each card's cost, types and text (done on the server's side: the
clients aren't using it yet; the welcome still sends `cost`, `types` and `summary`). It's an array with an object
for each set (`{"set": "Base", "cards": [...], "removed": {"cards": [...]}}`; `Basic` is Copper to
Curse), with `cards`, `piles`, `events` and `landmarks`, those it has, and `removed`, an object of the same
arrays for what its 2nd edition removed (an object, not a list of cards, so a removed Event or
Landmark has a place too). An entry has `name` (a client makes the slug from it, as `Slugs.kt` does), `cost` (as `CostInfo` writes it; no cost for a
Landmark), `types` (the printed ones, in printed order), `pile` (only for a card in a pile of another
name: Sir Michael in Knights, the Ruins in Ruins, Prizes, Rewards, a split pile's cards in "Encampment/Plunder"),
and `text`: a list with a string for each side of the card's dividing
line (so most cards have one, and Moat two), a line break inside one "\n", with the same tokens as the
server's text plus `{VP}` and, for the Debt token itself, `{D}`. No bold or other markup. A Treasure's
$ and a Victory card's VP are in its text as printed, with no `coinValue` or `victoryPoints` field
(the text is what's shown; a client that counts reads the game's state, not this). The dividing line
itself isn't kept beyond the split.
Everything but `text` is made from the card definitions (`Encyclopedia.kt`), checked by `EncyclopediaTest`,
and written again by `dominion encyclopedia`; the text was imported once from the wiki's list of cards
(`resources/cards.html`, with `tools/import_card_text.py`, which says what it couldn't match) and is the
file's own now. Intrigue's 2nd edition renamed Harem as Farm, which the wiki's list has as "HaremFarm".
**The clients use the encyclopedia (protocols 21 and 22).** The server no longer describes cards: the welcome's
`cards`, `events` and `landmarks` are lists of names. A pile that isn't a card (Knights, Castles, Empires' split
piles, the Ruins, Prizes and Rewards) is an entry in its set's `piles`, with the Randomizer's `cost` and `types`
(the Ruins only types, Prizes and Rewards neither) and a `text` saying what's in it, which starts as the engine's
summary of it and is the file's to edit; a card in one says its name in `pile`. The kingdom lists a pile by
that name. (Protocol 22 took the welcome's own description of piles, `CardInfo`, away.)
`OfferedCard`, `OfferedEvent` and `PileInfo` have no `cost` (nor any message a `slug`: a client makes it
from the name, `slug_of` in the Python client). What differs from the printed card comes with each
view: `typesNow` (now against the *printed* types, so Charlatan's Curses are in it all game) and the new
`costsNow` (name to cost, for the cards that cost something other than printed: Bridge, Quarry, Highway,
cost tokens), so a question's cards cost what the view of that question says. The Python client reads the
file as `encyclopedia.py`, from the package itself (so in the download too), and shows a card's text from it, its paragraphs divided by " / ".

**Structured prompts, a card choice's first (protocol 23).** A card question (`Ask.Cards`) has `wording`, what the
engine's own prompt was worded from, for a client with words of its own: `allowed`, a `SpecInfo` (the
`CardSpec` as data: `types` any of, `notType`, `names`, or `pile`, then `costs` (`upTo`, `exactly`,
`lessThan`, `between`), `except`, `exceptTypes` and `where`, the last in the server's words), `min` and
`max` as the card asked (no `max` is any number: the ask's own `min` and `max` are what can be
picked), `verb` where the card's isn't the purpose's, `suffix` ("for +1 Action"), `doneBy` (a player's
name, for a choice made for them) and, for a gain, `to` ("hand", "deck", "deckBottom"; none is the
discard pile). Where the cards are comes from the options' zone. `wording` is left out where a card
wrote the prompt itself (the Buy phase's "you have $5"); the `prompt` stays as the fallback. The
Python client doesn't use `wording` yet, since it shows the prompt.

**Option questions say what each option is (protocol 24).** `Ask.Option` and `Ask.Options` have `keys`, one
`OptionKey` for each option at the same place: `kind` "choice" is one of a card's own `Choice` enums (`card`
the card or Event or Landmark it's in, `group` the enum's name, since a card can have two, `name` the
constant: `Minion` / `Choice` / `COINS`), "card" or "pile" by `name`, "yesNo" (the hand-written yes/no
questions, which are option questions of "Yes" and "No"), "none", or "other" (shown by its label alone).
So the card asking is the `card` in its options' keys, and a client words the question and each option from
those. The `OptionsChosen` event has the same `keys`, for the log. The engine needed nothing new: the
choice's value was already there, and the keys are made from it when it's sent (`OptionKeys.kt`). The labels
and the prompt stay, as the fallback. Still unstructured: the hand-written name prompts.

**A name question says which card is asking (protocol 27).** `Ask.Name` has `card`, next to `why` and
`about` (`nameACard` takes the asking card, as `yesNo` does). Its `suggestions` stay a list of names: a hint, since
any card may be named. This ends what's unstructured: every question has data a client can word it from, with the
prompt as the fallback.

**Yes and no says who's asking.** A yes/no that isn't about a card (`mayDo` is: it has its purpose and card) is
an option question, so its `yesNo` keys carry the `card` asking (`yesNo(prompt, asker)`: Chancellor, Messenger,
Scavenger's "put your deck into your discard pile"). A card's own "choose one" is not numbered (`Minion-1`):
its key is the card, the enum's name and the constant's, which don't change if a choice is added or
reordered, and say what the choice is.

**The Python client words its questions from the data (`prompts.py`).** Card choices from `wording` and the
question's zone, yes/no about a card from its purpose and card, the Chancellor-like yes/no from the asking card,
a name from `why` and the card, Coffers, Debt and overpaying from their purposes. Left to the server's words: a
card's own prompt (no `wording`), option questions (their labels are the cards' text), a bid (what it's for, Mountain
Pass's VP, isn't in the data), and a choice from more than one zone (Raze, Hermit). A script that played random games
and compared the two wordings found them the same on every question it checked (a few hundred, in 40 random
kingdoms), apart from what it fixed: a Supply choice's piles are one zone, and a suffix or a `where` has its amounts as
tokens. Qualifiers are worded in a fixed order (cost, other than, isn't, then a card's own), where the Kotlin does it in
the order the card gave them; no card has two kinds yet.

**The engine's own questions say which they are (protocol 34).** The questions the engine asks of its
own accord, not a card's, had only the server's words; now each carries what a client words it from, and the
client is where players' words come from, with card-specific words to follow into `encyclopedia.json` (shared
data, so no client repeats them). A card question has a `step` for the turn's own and the like: "actionPhase",
"treasures", "buy" (the $ is in the view's turn), "playFirst", "discardOrPutBack" (Spy's: whose card is the zone's
owner), and "react", a response window's, with `reactingTo` (what happened, whose, and the cards: "Bot played
Militia. Reveal a Reaction?"); a window among things that aren't all cards (an Embargo token) is an option question
with the same `step` and `reactingTo`. In the engine a `Step` is a sealed interface on `CardChoice` and
`OptionChoice`, given by `chooseCard`'s and `chooseCards`' `step`; `Step.React` carries an `Occasion`, plain data made
from the occurrences, so no choice holds a `Play`. An option question says `ownPrompt` when the card wrote its own;
otherwise the prompt is "Choose one", or "Choose two" for `Ask.Options` (so `choose` and `chooseSeveral` take a
nullable prompt, null for the plain one). Putting cards in order has a `purpose` ("topDeck", "putBack", or "other" for
a card's own), through `Decider.orderCards`; a bid names its `card` (Mountain Pass, a Landmark: so every `asker` is
now a `CardShaped`, the sealed interface that cards, Events, Landmarks, Boons, Hexes and States share, with their name); discarding down has `downTo` in
its `wording`; and trashing or discarding from the hand by number alone (Chapel, `discardFromHand`) now sends its
`wording`, as other card questions do, rather than a prompt made from it. In 40 random served games the client worded
4,475 of 4,510 questions itself (and Changeling's exchange too, once it had words for it), the same as the server's
words but for one (Necromancer's own "face up in the trash"); 4,080 of them it couldn't word before. Left to the
server's words: card questions with words of the card's own (a `source`, a prompt), and option questions with
`ownPrompt`.

**Every question names what's asking it (protocol 35), and samples keep the wordings together.** `Question.asker` is
the name of what's resolving innermost when it's asked: the card being played (Remodel, not the Throne Room that
plays it, once it does), the card whose ability or Reaction resolves (Watchtower), the Event, the Boon or Hex, or
the Landmark or State whose ability it is (Mountain Pass, Deluded); none for the engine's own questions (the turn's,
and a response window's: "Reveal a Reaction?" is the engine's, though Moat is offered). `Game` keeps a stack of what's
resolving (`Game.resolving`), pushed where card code is run: a play's instructions, an Event bought, a Boon or Hex
received, a response resolving; an `Ability` and a `Response` carry their `asker`. The Python client starts the prompt
with it ("Remodel: Trash a card from your hand"), unless the prompt names it already.

Wording on the client risks the two wordings drifting apart, so `dominion prompt-samples` plays 60 bot games (fixed
seeds, random kingdoms from everything) and writes the first question of each kind and prompt, as sent but without the
piles, to `data/prompt-samples.jsonl` (now `client/tests/prompt-samples.jsonl`, beside the test, as only it reads it); the client's `tests/test_prompt_samples.py` checks it words each as the server
does, wherever it words one. Write the samples again after changing a wording on either side. Its first run found
five differences, each settled the client's way, which took words out of card code: the reaction to an Attack says
"You played" to the player who played it; a `where` clause comes after the cost (Locusts); Exorcist and Necromancer
lost their own `source`s (cards picked out of a zone are from that zone, as a question sent says); and the bid names
its asker in place of a `prize`. The client words 366 of the 386 samples itself.

**Cards' own words are in the encyclopedia (protocol 36): first, their choices' labels.** A card's choices are an enum
marked `WordedChoice` (Minion's `Choice`), constants alone; their words are in the card's encyclopedia entry under
`options`, by key: the constant's name, after the enum's if it isn't `Choice` ("First.COPPER": Count has two). The
server reads them from the copy of the encyclopedia the build puts in the jar (`CardWords`), so the server, the log
and every client say the same words, kept in one place, out of the Kotlin. `dominion encyclopedia` writes each card's
keys from its enums and keeps the words, and a test checks each has some. A label with a number in it has a
placeholder, filled from the numbers the card gives as it asks (`choose(..., numbers = mapOf("cards" to mat.size))`):
`{cards}` the number, `{$coins}` as $ (`{$3}`), `{cards:card}` with a noun, plural unless it's 1, which ended Native
Village's "the 0 card(s)". The numbers go with the question (`Ask.Option.numbers`), and the client words a choice from
its key the same way (`option_labels`), the server's label as the fallback. Tests pick a card's choice by its value
(`script.option(Charm.Choice.GAIN_ANOTHER)`, `script.options(Pawn.Choice.CARD, ...)`), never by its words, so
rewording a label in the encyclopedia changes no test; only cards (by name) and an ability in a response window are
still picked by what they're called. The prompt samples now tell option questions apart by their labels too, so they hold 64 cards'
choices, 34 of them different, all worded alike on both sides.

**No English in card code (protocol 37): cards' questions are general, or the card's own words by key.** The cards'
own prompts, suffixes, `where` clauses and the rest went, each to the first of these that could say it:
- *The engine's grammar*, where several cards share a pattern. New purposes: `GAIN_COPY` ("Choose a card you have in
  play to gain a copy of": Changeling, Mint, Pilgrimage), and `GIVE` says who'll gain ("for Bob to gain": Swindler,
  which now chooses from the Supply like any card choice). Sources: cards in play are "you have in play", and cards
  from several of the player's own zones are "from your discard pile or your hand" (Hermit, Raze, Death Cart),
  counting only the cards the spec allows, as the question offers. `CardRule.DifferentNames` makes them "differently
  named" (Temple, Pilgrimage). "That you don't have a copy of in play" is a qualifier of its own (`noCopyInPlay`),
  since Shop, Conclave and Imp share it. A name question is worded from its `NameFor` and asker, as the client already
  did; a choice to put cards back is `putBackInAnyOrder` (Wandering Minstrel). "Put your deck into your discard pile?"
  is a step (`mayPutDeckIntoDiscardPile`: Chancellor, Messenger, Scavenger), and Changeling's exchange is a plain
  `mayDo(EXCHANGE)`.
- *The card's own words*, for what's truly its own: an enum in the card, `enum class Words : CardWord`, whose
  constants are keys into its encyclopedia entry's `words`, as choices are into `options`: a suffix (Hamlet's "for +1
  Action"), a whole prompt (Secret Passage's), an option question's prompt (Crystal Ball's), a `where` (War Chest's).
  A word that needs values is given them with `about` (`with` until protocol 38): `Words.TWICE.about(card = boon)`.
  Besides a number, a placeholder can be a card (`{card}`: its name) or a player (`{player}`: their name, or "you" to the player asked;
  `{player:possessive}`: "Bob's" or "your"), so Oracle's prompt is one sentence for both. A `CardWord` is a
  `CardText`, and so is one given values, so the engine takes either wherever words go: `suffix`, `where`,
  `choose`'s and `chooseCard`'s prompts, `mayDo`'s suffix, `yesNo`. On the wire each is a `Phrase` (`PhraseRef` since
  protocol 38: the card, the key and the values; players by seat), in `Wording.suffix`, `SpecInfo.where`, the asks' `words`, and `YesNo.suffix`; the
  server words them from the jar's encyclopedia for its own prompt, and the client from its copy (`phrase_words`).
The only prompts still written in Kotlin are the engine's own (in `game/`), and the String-taking `chooseCard`s are
`internal` for those. With this the client words every one of the 401 sample questions itself.

**Three fixed placeholders, the same for every card (protocol 38).** What fills a card's words is no longer
named by each card: there are three, `{card}` (a card's name, or a Boon's, a Way's...), `{player}` and the number
`{n}` (`{$n}`, `{n:card}`), and a word is given them with `about`, whose parameters are those three:
`Words.WHO_GAINS.about(card = discarded, player = player)`. Named arguments of one ordinary function, so a misspelled
one or a value of the wrong kind doesn't compile, where `with("plyer" to this)` failed only when asked; and a test
checks every template has only those placeholders. On the wire a `PhraseRef` has them as fields (`of`, the card whose
words they are, `key`, then `card`, `player` by seat and `n`), so there are no names to send and nothing to say what
each value is, and the option labels' `numbers` are one `n`. No card's words had two of a kind, and of the cards
not yet implemented (Renaissance to Rising Sun, and the Promos) none looks to: Friendly's "discard a {card} to gain
a {card}" is one card twice. One that does gets a fourth slot. Tried first, and dropped: each phrase a data class
whose fields were its values, read by reflection (no strings, but reflection for every card's words), and its
values as a list of `{name, type, value}`.

**The server words every prompt, in rich text (protocol 39).** Where the last paragraphs led was the client wording
every question from data, which would have had every client (this one, and a graphical one in HTML to come) carry a
copy of the grammar, the phrasebook and a template engine, kept the same as the server's by tests. Instead the
server words them all, and marks what a client wants to show its own way in the text, as it already marked amounts:
- *Rich text.* A prompt and an option label are text with tokens in braces: the amounts as before (`{$3}`, `{P}`,
  `{D8}`, `{VP}`), a card as `{card:Gold}` (its name, or a pile's, a Boon's, an Event's...) and another player as
  `{player:1}` (a seat). The player asked is the plain "you". A client colors the cards and names the players;
  one that wants plain words (a log) reads `{card:Gold}` as "Gold" (`readable` in Kotlin, `plain` in the client).
  The log may be plainer still: "Bob chooses COINS" would do.
- *The grammar marks names as it writes them.* `CardShaped.token`, `Player.calledBy(to)` ("you" or `{player:1}`)
  and `possessiveFor(to)` ("your" or `{player:1}'s`) are where names go into the engine's prompts: `CardSpec`'s
  nouns (with `withArticle` looking past `{card:` for "an"), `yesNoPrompt`, the source and `doneBy` of a card
  choice, the bid, the reaction windows' "Bob played Militia", naming a card, overpaying, a zone's owner. An option
  that's a card, a Supply pile or anything card-shaped is labeled by its token (`labelOf`).
- *The phrasebook.* The cards' own words moved out of the encyclopedia, which clients read, into
  `src/main/resources/phrasebook.json` (once in a `data` folder of its own), which only the server reads (from the jar): for each card, Event, Landmark, Boon, Hex or
  State with words of its own, its `options` and its `phrases`. The cards' enums are `Phrases` (`CardPhrase`), and
  `Phrasebook` reads them. Templates have the three placeholders, with forms after a pipe (`{n|card}`,
  `{player|poss}`; a colon is now for a token's kind and value), and a card written into the words is marked by
  hand: "Gain a {card:Gold}". A test checks each marked name is one the encyclopedia has. Marking by hand, not by
  looking for names in the text, since some names are common words (Raid, War, Fool).
- *What the protocol dropped.* With nothing left for a client to word, everything sent only for that went:
  `Question.cards` (and `cardsMentioned`: the tokens say which), `Ask.Cards.wording` and `words`, `Ask.Option`'s and
  `Ask.Options`'s `ownPrompt`, `n` and `words`, `YesNo.suffix`, and `Wording`, `SpecInfo`, `CostConstraint` and
  `PhraseRef` with them, and `OptionsChosen.cards`. In the engine the choices lost what carried them (`CardWording`,
  `CardChoice.wording` and `words`, `OptionChoice.ownPrompt`, `n` and `words`, `YesNoChoice.suffix`). What a client
  needs to *act* on stays: `keys`, `step`, `asker`, `reactingTo`, the purposes.
- *The client.* `prompts.py` is gone: the prompt shown is the server's (`Screen.rich`), after its asker
  (`{card:Remodel}: ...`) unless it names it; what's typed is matched against the labels as plain words. The prompt
  samples are now a record of the server's prompts, and the client's test checks each prompt and label is rich text
  it can show: known tokens, cards the encyclopedia has, players in the game, no placeholder left.
- *The last English out of card code (round 4).* An ability's `about` (what the "In effect" list says it does) is a
  `CardText` from the card's `Phrases` too, not a string: `whenBuys(player, about = Phrases.VP)`, `atEndOfThisTurn(…,
  about = Phrases.DRAW.about(n = cards))` (Farrier: "+{n|Card}"). It's optional now (`CardText? = null`), since
  the list shows only `game.abilities` and the rules' own abouts: the abilities a `GlobalAbilities` rule makes
  fresh for each occurrence (Footpad's, the Landmarks'), and the engine's Trashing token, are never listed, so
  they dropped theirs, and the rule's one `about` (required) says what they do. An `Extension`'s `shown()` is a
  list of rich-text lines (one per card: War Chest's names, Necromancer's face-down Zombies, which one fixed
  `{card}` slot couldn't hold together), worded by the card's `Phrases` (`.inWords()`) where a card owns it and by
  the engine where it does (the Adventures tokens, with the Journey token moved into `Tokens.kt` beside them).
  The forms after a pipe take a noun of more than one word (`{n|Coin token}`).
  Words a card needn't have: where the engine can say it, it does. `gainCard` takes the cards to gain from when
  they aren't the Supply (`from`: Joust's Rewards, Tournament's Prizes and Duchy), a choice can say where the card
  goes (`into`: "to Bob" for Masquerade, "onto your Island mat"), `putACardAnywhereInDeck` is Secret Passage's
  question, and `CardSpec.or` joins a type with a name ("a Prize card or Duchy"). Crown no longer says "twice",
  as Throne Room and King's Court don't: the prompt follows the card's name.
- *No "you" in a card's words.* A card's words are fixed once (an ability's `about` when it's set up) and read
  by everyone, and a "you" would need its verb to agree ("you gain" against "Bob gains"). So a player filled into
  a card's words is always a token, even the player asked, and a client marks its own player's name its own way:
  bold with colors on, after an asterisk with them off ("*Bob gains a Curse"). The "In effect" lines are the same
  for everyone (`inEffect(game)`, no viewer): "This turn: Cards cost {$1} less ({player:0}'s {card:Bridge})". The
  engine's own prompts, whose grammar is in Kotlin, still say "you" and "your" to the player asked (`calledBy`,
  `possessiveFor`: "Trash a card from your hand", "You played Militia. Reveal a Reaction?"), since there the
  grammar is right for each.

**Where the cards are is on the question (protocol 26).** `Ask.Cards` and `Ask.Buy` have `zone`, where all
of the options are, when they're all in one (nearly always); an `OfferedCard` then has no `zone`. Where they
aren't (Hermit: the discard pile or the hand), there's no question `zone` and each card says its own. The
Python client puts the question's zone on each card as it reads the message (`with_zones`), so the rest of it
is as it was.

**Amounts and payments have a purpose (protocol 25).** `Ask.Amount` has `purpose` ("bid", "payDebt",
"spendCoffers", or "other" for one without), and for a bid the `highBid` so far and the seat that made it
(`highBidder`), none if no one has bid; what a bid is for (Mountain Pass's VP) is only in the prompt.
`Ask.Payment` has `purpose` ("overpay"). The card is the `subject` where there is one. The prompts stay as the fallback.

**The Python client shows emoji and colors by default** (`--plain`, `-p`, for plain text: `--symbols plain
--no-colors`; each of those still works alone, and a later option wins: `--plain --colors`). They're
settings of the client's `Screen` and its command lines (`add_display_options`); `Screen()` itself still
defaults to plain, so tests don't have to ask. The Kotlin `demo`'s own `--symbols` and `--colors` default
to plain, as they were.

**The Python client shows a cards question as columns of zones.** Each zone is a column: your hand,
what you have in play (on your turn), and any other zone the options are in or that has cards out for the
moment (revealed, looked at, anyone's). The options are numbered where they are, at the top of their
column, and the rest of its cards are under them without numbers. So two Estates in two zones (Hermit)
are just two numbers. Options in several piles outside the Supply share one column, named for the type they
have in common (Exorcist's "SPIRITS"), or "PILES". On someone else's turn their cards in play are left out: what they played is in the
log and the question's prompt, and where their cards are the choice, they're a column anyway. Columns
that don't fit across the terminal go one under another. Other zones (mats, cards set aside) stay as lines
under the columns; `zones` shows them all as columns. A question about the Supply (a gain, a buy) shows
only the Supply, every pile, with numbers kept all game (`supply.py`), and a pile that can't be chosen without its
number, as in the columns (fading it was tried, and looked too like the Night cards' color):
Copper to Curse are 1 to 7, and 8 to 10 are kept for Potion, Platinum and Colony even in a game without
them, so the kingdom is always 11 to 20 (by printed cost, worked out once a game, since a used-up pile
can't say). Then the Bane, then Ruins (seldom wanted), then the Events. The numbers are the client's own:
the server's options are still sent by id.

**`info` says what the cards in front of you do; `details` does it with every question.** `info` covers the
cards the question shows: in a cards question every card in its columns (the whole hand, not only the
options), in a Supply question the kingdom and the Events (not the basic cards), in a "choose one" the options
that are cards, and the card asking, if any. Cards with a short text (below) are shown side by side, as many
to a row as fit; the rest with their cost and whole text, a line each (no types: the color says those, and
`cards` has them). `cards` shows the full texts, as a table: alone, of the cards numbered in the question (every card in the
game where none are, as in the pause); with `all` (or `-a`), of every card in the game. The table: each card's name and cost over its
types (two to a line at most, split after a hyphen, and fewer if they're longer than the name and cost), and its text beside
them, wrapped to the terminal's width (`shutil.get_terminal_size`, at least 30 wide), its lines kept but its
bonuses ("+1 Card, +2 Actions") together. With cards after it (`card` is the same command), it shows only those: numbers in the question shown
(the Supply's fixed ones too, even those not shown), or names, a start of one or a name with its spaces
(`cards 2 throne room`), looked for in the question, then the game, then every card there is. With `details` on, a cards question puts each
card's short text under it in its column instead, so nothing is said twice; below the columns come only the
card asking and the cards with no short text. Other questions (the Supply, "choose one") show them below as
`info` does: under each pile, the Supply table would no longer fit on a screen.

**Short card texts.** An encyclopedia entry may have a `brief`: a reminder of what the card does, written
by hand, for `info`. It's up to 3 lines of up to 24 characters each, measured as shown with plain symbols
("$2"; emoji take a little more), in rich text: `{$2}`, `{VP}`, and `{card:Gold}` for a card it names. The
Kotlin writer keeps it as it keeps `text`. Basic, Base and Intrigue have them (with their 1st-edition cards);
a test asks every card of those sets for one, so add a set's name to `SETS_WITH_BRIEFS` in the client's
`test_encyclopedia.py` once its briefs are written. The style, so the sets read alike:

- Vanilla bonuses as printed, two to a line, with commas: "+1 Card, +1 Action", "+1 Buy, +{$1}". "+Action"
  (no number) is +1 Action where space is short, in a list of choices: "+Action/+Buy/+{$3}/{card:Gold}".
- "Others ..." for what an Attack does to each other player: "Others gain a {card:Curse}".
- "Attacked: ..." for a Reaction to an Attack (reveal it from your hand when another player plays one).
- "Upgrade a card by {$2}": trash a card from your hand, gain one costing up to {$2} more ("by exactly {$1}"
  for Upgrade's). "Gain a card up to {$4}": costing up to.
- "Topdeck" a card: put it onto your deck. "Top 4": the top 4 cards of your deck. "to hand": into your hand.
- "X->Y" for "if X, then Y", with "Act", "Tres", "Vic" where space is short: "Act/Tres->topdeck it".
- "May ..." for "you may". Leave out what the card's type or the question already says (reveal your hand).
- A Victory card's VP and a Treasure's $ as printed, a line each: "{$2}", "2{VP}".

**Card name colors are the console's too (done).** Same idea as the symbols: text holds plain
names, and `--colors` wraps a card's name in an ANSI 24-bit color where the console *lists cards*
(`cli/NameColors.kt`): the kingdom line, the hand and other zones (`grouped`), the option lines and
the Supply. Log messages and prompts stay plain, so nothing searches text for names (an earlier
regex version did, and was dropped). (Since protocol 39 a prompt marks its cards as tokens, `{card:Gold}`, and what
follows is gone.) Since protocol 16 a question and a `optionsChosen` event carry
`cards`: the names of the game's cards that their prompt and options mention (`cardsMentioned`, found
on the server, once, in a closed list of names, as whole words), and a client colors those names where
they are in the text. So a choice of piles (Ferry, Embargo), "Gain a Silver" and a prompt like "Where
in your deck should Copper go?" are colored, and the client still never looks through text for names. The color comes from the card's *printed* types, first match
in this order: Treasure, Victory, Curse, (Shelter, Night), Reaction, Reserve, Duration, Action.
`NameKind` already holds the colors for the non-card things (Event, Landmark, Project, …) for when
they exist; Shelter and Night wait for their `CardType`s. Action's gray is close to the default
text color, so Actions look uncolored.

**Card code says what happens, not how (done).** So that cards read like their text:
 - Choosing a card and doing something with it is one call: `trash(TreasureCard except Copper,
   from = revealed)`, `discard(named(Estate), from = hand, optional = true)`, `putOnDeck(…)`,
   `reveal(…)`. Each returns the card only if it was moved, so `!= null` is "if you do" (Baron,
   Mountebank, Anvil). `trashFromHand` and `putOnDeckFromHand` are these with `from = hand`.
   Mint and Bureaucrat still choose, then reveal: their bots choose by the gain and the
   put-onto-deck, which the reveal's purpose wouldn't tell them.
 - Inside `attack { }`, `attacker` is the Attack's play, for what its player chooses or sets up
   (Thief, Swindler, Corsair), in place of saving `this` under another name first.
 - `Copper in inPlay` and `hand.find(Copper)` ask a zone for a card by name.
 - `putIntoHand`, `putAllIntoHand` (like `discardAll`, minus the shared window), `putBackInAnyOrder` (revealed or looked-at cards), `putOnDeckFromHand(n)`
   (Ghost Ship, Secret Chamber), and a `suffix` for `discardFromHand` ("for +$1 each") replace
   `game.move(…, hand)` and hand-written prompts.
 - A yes/no question about a card says what yes does to it: `mayDo(Purpose.TRASH, card)`
   (Mining Village), `mayDo(Purpose.PLAY, …)` (Sailor, Vassal), and `mayPutOnDeck(tracked)`
   (Herbalist, Tiara, Treasury, Alchemist), which doesn't ask once the card has moved. It reaches
   the decider as a `YesNoChoice` through `Decider.confirm`, whose default asks "Yes"/"No" (test
   scripts' `yes()`/`no()`); the bot overrides it to judge by purpose, instead of reading the
   prompt. Before, Herbalist and Tiara posed theirs as a one-card `chooseCard` just to carry a
   purpose. A plain `yesNo` is left for questions not about a card (Chancellor).
 - The console overrides `confirm` too, for a default by purpose: Enter is no to trashing (a slip
   never trashes a card) and to exchanging for a Changeling (nor gives up the card gained), and
   yes to playing (Vassal, Sailor); setting aside and putting onto the
   deck are judgment calls, so they need y or n, as does a plain `yesNo`. The prompt shows which,
   the capital letter being Enter's answer: `(y/N)`, `(Y/n)`, `(y/n)`. The default is the
   console's, not the card's: a bot never presses Enter, and a script answers every question.
 - Where a card goes is one value, a `Destination` (game/Zone.kt), not a zone plus a placement.
   Every zone is a destination, meaning its top; a deck also has `deck.onBottom` and
   `deck.under(n)`, the only places a card can go other than a top. So `gain(card, hand)`,
   `game.move(card, deck.onBottom)`, and no `placement` argument that only ever mattered for a
   deck. `Placement` is what the engine and the `Moved` event use to say where in the zone that
   was. (`onBottom`, because `Zone.bottom` is already the card on the bottom.)

**Cards gained somewhere other than the discard pile (Nomad Camp has it; the rest are for Nocturne).** Den of Sin, Ghost
Town, Guardian and Night Watchman are gained to your hand instead of your discard pile; the
1st-edition Nomad Camp, to your deck. Rules § "Gain to your hand/deck": this replaces only the
discard pile. A gain that names another place wins (Artisan gains Den of Sin to your hand,
Armory to your deck, Blockade sets it aside), and when-gain abilities can still move the card
afterwards. It isn't a when-gain or when-would-gain ability, just where the card goes (Nomad
Camp's entry; the hand case changed an earlier ruling). So a gain doesn't need to tell "no place
given" from "the discard pile", and no window is needed: one optional member on `CardDef`, and one
check in `Game.gain`, which every gain goes through (buying included):

```kotlin
open fun gainedInsteadOfDiscardPile(gainer: Player): Destination? = null  // Den of Sin: gainer.hand
val dest = if (to === player.discard) card.def.gainedInsteadOfDiscardPile(player) ?: to else to
```

Open question: Possession says the possessing player "always" gains to their discard pile.
That's most likely about gains the possessed player made to their hand or deck (Artisan), so a
Den of Sin would still go to the possessing player's hand, as this check does; but Den of Sin
isn't among the cards Possession's entry names, and there's no ruling either way.

Still to do, in order of value: one choice about where a card goes (Watchtower, Tiara, Loan,
Crystal Ball, Pearl Diver, Navigator all ask "trash it, discard it or put it back?" in their own
way), which would also let bots judge it in one place; then a general token mechanism (Embargo,
Pirate Ship, Trade Route each record their own event), best done when a set needs more of them.

**Revisit: playing around Corsair.** The bot plays every Treasure: those with abilities first
(later ones reveal or draw), then Silver, then Copper and Gold. So under Corsair it loses a Silver rather
than a Gold when it has both. That's all it does. Treasures that count what was played before
them (Bank, Fortune) should go last when they're added; past that, a per-card play order may
be worth having. Better play:
only lead with a Silver when a Corsair is actually affecting it; when it has no Silver, keep a
Gold back if the rest already pay for what it means to buy (which means choosing the buy before
playing Treasures); and weigh Corsair when deciding whether to buy Silver and Gold at all.

Meanwhile `BalancedBuyRules.avoids` lists cards it plays badly and never buys (Lurker, Wishing Well,
Treasure Map, Lookout). Some first-edition Seaside choices are matched by their wording, as
Native Village's is: Embargo always goes on the Curse pile, Pirate Ship raids until the mat
has 3 tokens, Pearl Diver moves only an Action or a non-Copper Treasure to the top, and Navigator
never discards (option 0 by default). The first-edition Base set cards ask with card choices, not wording, where
they can: Spy asks the Spy's player to pick the revealed card to discard, as `DISCARD` for
their own (junk goes) and `DISCARD_THEIRS` for another's (good cards go), and Thief's gain is a
`GAIN` choice that may take several (the bot takes every one it would buy, best first).
Chancellor is a yes/no, and the bot always says yes. BalancedBuyRules never buys cards under $3, so it never buys
Embargo or Pearl Diver at all. Neither buy rule buys a kingdom Victory card that isn't an Action
(Gardens, Duke, Farm, Tunnel), so the bots only use Tunnel's Gold if they're handed one
(Masquerade). Lookout is the forced-trash problem: with no junk among the 3 cards it
looks at, the bot trashes the cheapest, and in one test game both bots trashed their decks down
to a few cards and the game never ended.
A safety net for decks like that: both buy rules want Copper (at the lowest priority) while the
deck's Treasures make under $3 in all (`needsCopper`), so a bot that lost its money can rebuild.
Each step above should let entries come off that list.

**Later, maybe:** lookahead (copy the game, try each option, score the result). `Game` is the
single root with no back-references (tests check this), so copying it is feasible. One catch:
abilities hold card code as lambdas, which can't be copied field by field. They use only their
receivers and plain values, so a copy can share them, as long as the cards, players and handles
they hold are mapped to the copy's. Only worth it for a strong bot.

## The log: what each player sees

The goal: one log, written for each viewer, with exactly what they could see at the table.

**What's open information** (Rules § "Open information"). Everyone: the trash, the play area,
cards set aside face up (mats too), pile sizes, how many cards are set aside face down, hand
sizes, and only the top card of each discard pile. Only you: your hand, your face-down cards,
how many cards are in your deck. Nobody: the cards in a deck.

**Done: who sees which card moved.** Each zone has a `Visibility` (game/Zone.kt): everyone, its
owner, the top card only (a discard pile), or nobody (a deck). Hands, decks and discard piles
are fixed per kind, face-down zones are the owner's, and a set-aside zone is open to everyone
unless it's one a player is looking at (`lookAtFromDeck`, `lookAtBottomOfDeck`). This is the
Java version's `Access` rule: a viewer sees which card moved if they could see it at either end.
A discard pile needs two more facts on `GameEvent.Moved`: `fromTop` (it was the top card, which
everyone saw: Watchtower moving a card just gained) and `together` (how many were discarded at
once: several show only how many, Rules § "Discarding cards").

`Sight` (game/Sight.kt) applies the rule: it turns each event into what one viewer sees, and a
move they couldn't see becomes a `GameEvent.UnseenMove`, which has no card in it. Both kinds are
a `GameEvent.CardMove`. It follows `TurnStarted.controlledBy`, so during a turn someone else
controls (Possession), the controller sees what that turn's player sees. With no viewer, it's
what someone watching sees: only what's open to everyone. A client words only what
`Sight` gives it (the Python client's `EventRenderer`; the Kotlin `EventFormatter` did, until protocol 15), "a card" for an unseen move, and decides which moves get a line from that
alone, so a line can't give a card away by being there or not. That replaced its hand-written
redaction (Pearl Diver, face-down mats, passing, setting aside) and its two memory variables
(`justGained` became `fromTop`; Pearl Diver's put-back is matched by the zone the card went to).
Changes the log shows: several cards discarded at once (Militia) are "Bob discards a card x2"
(since, "Bob discards an Estate and 1 other card": the last discarded is on top of the pile, so seen),
Library's set-aside cards are named for everyone (they're face up), and the bots' demo no
longer names passed cards (it's someone watching). Tests: `SightTest`, and the Python client's `test_events.py`.

**Done: choices.** A choice among a card's options goes into the log as an event of its own,
`GameEvent.OptionsChosen` ("Bob chooses: +1 Card and +$1"), recorded by `PlayerScope.choose`
and `chooseSeveral`: the decision, before the draws and bonuses that are its effects. A
`choose` can leave it out (`inLog = false`): whether to respond to something, since choosing
none could give away a Reaction in hand; a plain yes or no, whose effect, if any, is logged in
plainer words (Chancellor); and Jester's "who gains a copy", which the gain shows. Choices of
cards need no event: what's done with the cards is already a move in the log.

**Done: draws and bonuses.** A draw is one move per card, then a `GameEvent.Drew` with how
many (public), recorded by `Game.draw`. The client's `EventRenderer` keeps the drawn cards as `Sight` gave
them, a name or nothing, and words them at the `Drew`: "You draw Silver, Gold", "Bob draws 2
cards". A shuffle in the middle comes first, as its own line. +Actions, +Buys and +$ are a
`GameEvent.BonusGiven` each, after this turn's changes (`Turn.giveBonus`); +Cards isn't, since
the draw says it, and neither is a Treasure's own $ (`produceCoins`), since playing Copper says
it. A `GameEvent.PhaseStarted` marks each phase, so the log can leave out what every turn does:
Clean-up's discards and its draw of the next hand (the hands drawn before the first turn too).
That also let the log show the turn player's own discards (Cellar), which it used to leave out
along with Clean-up's. The Python client joins a player's bonuses in a row into one line (`join_bonuses`:
"Bob gets +2 Actions, +1 Buy, +$2"), by the lines' text, as `collapse_repeats` does with repeats.

**Done: the log as a tree.** Each event has a depth (`Game.logDepths`, beside `Game.log`, sent as
`SeenEvent.depth` since protocol 40): what happens because of an event is one level under it. A play's
instructions are under the play, and so are Reactions to it, which come before its instructions (Caravan
Guard against Militia is beside Militia's +$2, not above it: both happen because of the play). The same goes
for a bought card's gain under the buy, an Event's effect, a Boon's or Hex's, and an ability's under its
"resolves" line. `Game.loggedUnder` makes a level, called right after the event is recorded. That's not the
asker stack (`resolving`), which would put a Duration's "resolves" line level with what it does, and has
no buy in it. Both logs mark each line with its place (`treeMarks` in `LogLines.kt`, `tree_marks` in
`events.py`): ". " for each level it's under, and nothing at the top, where a line used to be indented two
spaces under its turn's heading:

	Alice plays Militia
	. Bob plays Caravan Guard
	. . Bob draws a card
	. Alice gets +$2
	. Bob discards Estate and 1 other card

A first version marked each line "+" (an event others can happen under: a play, a buy) or "-" after bars
("| + Bob plays Caravan Guard"); the dots read more quietly. It's plain ASCII, so it shows on any console
without a fallback. Box drawing was considered: the client prints each line as it comes, so it can't know
which line is a level's last, and without that, the corners that make box drawing worth it can't be drawn.
A log printed after the game could have them. The marks are made in one function on each side, so changing
them later is one change. A bonus line joins the one before only at the same place in the tree.

**Done: the download site, in a repository of its own (`archo-site`).** The page players get the client from, with
how to install Python, and the zip. It's on a Windows server of its own, not the game server's, behind a Cloudflare
Tunnel. The site runs in place from its clone (`app.py`, with a Jinja page filled in on each visit), and the only
files made are the downloads. Its `update.bat` pulls it, pulls an ordinary clone of this repository beside it, and
runs `client/make_package.py` from there. So this repository keeps only the packager, and knows nothing of the site
but that `-U` asks it for `latest.json`.

Running `update.bat` is the release: the download must never get ahead of the game server, which refuses a client of
another protocol, so it's run when the server deployed matches master. A download's version is its protocol and the
last commit that changed `client/` (`44-1a2b3c4`), so a change to the page or to the Kotlin makes no new version, and
the version is in the zip's name, so a cache (Cloudflare caches zips) never serves an old one under the new name;
`latest.json` says which is current, with its checksum, and isn't cached. The package's `version.json`
(`make_package.py --version --site`) says its version, protocol and site, for `-U`.

It was first in this repository (`site/`), published by a scheduled task from `client-*` tags in a sparse clone, into
a folder a separate app served. That was too many steps and copies: a word changed on the page needed a release.

**Done: `-U`/`--update` in the client** (`update.py`). It reads `latest.json` from the site `version.json`
names, and if its version is another, downloads the zip, checks its checksum, checks every name in it stays in
the folder, and only then writes each file over the one in the client's folder, skipping those the same as
they were; then it stops. So `settings.toml` and the rejoin file, not in the zip, are kept; a module a newer
version dropped is left behind, which is harmless, and a player can always delete the folder and download it
again. "Another", not "newer": the site is the truth, so a release taken back is followed too. A copy run from
the repository has no `version.json`, and refuses (git updates it).

`Dominion.bat` may be what's running when `-U` replaces it, and cmd reads a batch file as it goes, from where
it left off: so the line that runs the client starts with `(goto) 2>nul &`. A `goto` with no label ends the batch
file, and the rest of the line, read already, still runs (tried in real cmd with a longer batch file put in its
place). It also gets rid of cmd's "Terminate batch job (Y/N)?" after Ctrl+C, asked only while a batch file
is running; so `hub.bat`, `update.cmd` and the server's start script (changed in `build.gradle.kts`) do the same. As ending
the file undoes its `cd`, the client is run by its path (`dominion\__main__.py`), not with `-m`. The pause for a double-clicked
window moved into Python for that (`__main__.py`, when the batch file sets `DOMINION_PAUSE`), and `__main__.py`
checks the Python version before importing anything that needs 3.12, for those who run it without the batch
file. `Update.bat`, beside it, is `Dominion.bat -U` for a double-click, its own last line the same;
double-clicked, it sets `DOMINION_PAUSE` itself, since `Dominion.bat` only knows it was double-clicked
when it was the one clicked. Planned: the server's protocol refusal saying its protocol as data, so the client can suggest `-U`.

**Done: a summary after each turn.** At the end of each turn, yours too, the Python client says
how the cards each player has (wherever they are: "your deck" as the end of the game counts it) changed in it:
the turn's player always, "nothing" if theirs didn't, and then anyone else whose did (a Witch's Curse).

	[Summary]
	Ann: +Smithy x2, +Gold, -Estate
	You: +Curse
	Bob: +1 card from Ann, -1 card to Cy

It's a diff, not a list of gains and trashes, so a card that left and came back isn't in it (a Fortress
trashed and back in hand), and a card that changed hands without being gained or trashed is (Masquerade's
pass). The server makes it, not the client: the game takes a snapshot of the kinds of card each player has
at a turn's start (`Game.cardKinds`) and compares it with the end, recording a `GameEvent.TurnEnded` with the
`CardsChanged` of each player whose changed, before what happens between turns (Outpost's extra turn is a turn
of its own, with its own end). It's sent as the `turnEnded` event (protocol 43), and the log has a line for it.

The one thing in it a player mightn't be allowed to know is which card Masquerade passed between two others,
the only way I know of for a card to change hands unseen (gains come from the Supply or the trash, which are
open, and trashed cards land face up). So `Sight`, which already decides who sees each move, keeps the moves
of the turn that changed a card's owner without its viewer seeing which card, and takes them out of the turn's
changes: each becomes a count, with the player it came from or went to ("+1 card from Ann"). The two players
in the pass see which card, so "Bob +Estate, because I gave it to him" falls out of the same rule. What's left
is exactly what the moves the viewer saw add up to, and a test checks that over bot games with every kingdom
card, for each viewer and for the game itself, which also checks the snapshot against the moves.

**Done: looking at cards.** Cards a player looks at go into a `LookingAtZone`, which only they
see, and `lookAtFromDeck` records a `GameEvent.LookedAt` with how many after the moves, just as
a draw does: "You look at Copper, Silver, Gold", "Bob looks at the top 3 cards of their deck". So
a card that looks needn't put the cards in its own prompt (Navigator and Survivors used to, and
Catacombs forgot). Revealing already had its `Revealed` event. While a question waits, the
status of both clients shows everyone's cards out for the moment ("Looking at: Gold, Estate",
"Revealed (Bob): Silver", "Looking at (Bob): 1 card"): zones `isMomentary` picks out, a plain
`Zone` a card made for the moment or a `LookingAtZone`. The full status (the `status` command)
shows them too, since a question among options (Catacombs') shows no status of its own.

**Still to do.** *Batches* of other moves: "Bob discards 2 cards" rather than "a card x2", and
"You discard Copper, Estate" (a `Drew`-like event after a `discardAll` would do). The "revealed" and "looking at" zones
are told apart where a prompt words them (`sourceOf`): "looking at" by its class, "revealed"
still by name. Bots read the game state directly; if they should ever play fair, `Visibility` is
what to limit them by.

*Where a card came from.* A move's line doesn't always say where the card was: "Alice trashes
Estate" reads the same whether it came from their hand or their discard pile (Hermit), or from their
deck (Lookout). Maybe every line should name the zone it came from ("trashes Estate from their
discard pile"), or at least whenever it isn't the hand. The `Moved` event already has its `from`
zone, so this is only wording, but it touches most lines of the log and their tests.

## Remote play: the protocol

The goal: play from another machine, first with a Python console client much like ours, later
perhaps a web page. The server runs the game; a client shows one player's side of it and
answers that player's questions.

**Send what a player sees and what they're asked, never the game.** The game holds what nobody
may see (deck order, other hands), and part of it isn't data at all: a game waiting on a
decision is a suspended coroutine, and ongoing abilities are lambdas. A client gets three things:
the questions put to its player, the log as that player sees it, and a view of the table as that
player sees it. Every answer is checked by the engine as it is now, so a client, however buggy or
dishonest, can't make an illegal move.

**Each message is data with its text already written.** The server words everything, as the
console does now (prompts, card summaries), and also sends the data it's worded
from. A first client just prints the text; a better one uses the data (colors by type, tab
completion, clicking a card) without having to word anything itself, so wording stays in one place.
Since protocol 39 the text is rich text, with the cards and players in it marked (`{card:Gold}`, `{player:1}`): see
"The server words every prompt, in rich text". The encyclopedia's card text is too, marked by hand (a script marked
every name once, and the few that are also words, "Count your deck", "Keep this", were left), so the client's `cards`
paints the cards a card names. An article before a marked name is written out ("an {card:Estate}"), since the text
is fixed; a `{card|a}` form waits for a template that needs one. (Not the log: its lines are worded by the client, since protocol 15. See "The log is worded by the client", below.)

**Naming things.** Players by their seat (`PlayerId`). Cards by their `Card.id`, but only while
the viewer can see them: a card that moves where they can't see it is "a card", with no id, so a
client can't follow it by id through a hand or a deck. (A client could still notice that the
Gold it saw gained is the same Gold played later. If that ever matters, give each card a new
alias whenever it goes out of sight.) Card definitions by name: the `welcome` lists every card
in the game, with its printed cost, types and summary, so a client can look cards up without asking.
The types are the ones it has all game (`Game.lastingTypesOf`: printed, plus what a rule of the
game adds, Charlatan's Curses). What changes for a while comes with each `view`: costs on the
piles and with each card offered, and `typesNow`, the cards whose types are different right now
(Inheritance's Estates), usually none. The `welcome` is the same whenever it's sent, so a resume
partway through a turn with Bridge or Inheritance doesn't leave the client with that turn's
costs and types for good.

### Messages

Over plain TCP, one JSON object per line, its kind in `"type"`. They're the classes in `remote/Messages.kt`,
written and read by kotlinx.serialization (`protocolJson`): a sealed type's subclass goes in
`"type"` by its `@SerialName`, a null field is left out, and fields a reader doesn't know are
ignored, so a newer server can add some without breaking an older client.

From the server (`ServerMessage`):
- `games`: from a server with several games (`dominion hub`, protocol 6), the answer to a
  `hello` with a name: the games there are (`GameSummary`: a number, the kingdom and Events, the
  people in it of how many seats for people, the bots, whether it has started, whether cheats are
  on). Sent again whenever the list changes, until the client is in a game, so one can still
  come after the client has chosen, before the answer.
- `seated`: the answer to a `hello` (or on a hub, to `createGame` or `joinGame`): your name, and
  a token that takes your place back if the connection drops. On a hub the token starts with
  the game's number and a dot, so a `hello` with it goes straight to that game; for a while
  after the game is over, too, which then sends the `welcome`, the events and `gameOver`, and
  closes the connection.
- `lobby`: before the game, who has joined (bots included) and how many players it's still
  waiting for; and in a game whose kingdom is chosen, the kingdom dealt, who chooses it, and whether
  it's `settled`. Sent to everyone joined whenever it changes.
- `error`: something that couldn't be used at all: a line that isn't a message, or a refused
  `hello` (wrong protocol version, no name, a name taken, an unknown token, a game already
  started), after which the connection is closed; also a line longer than 16K characters. On a hub, a refused `createGame` or
  `joinGame` (settings that can't make a game, a name taken there, a game started or gone)
  leaves the connection open, and the `games` come again, to choose from again: so a client
  shows its menu whenever `games` come and it isn't waiting for its choice's answer. With
  `tokenRefused` (protocol 49), it's the token that's no good: the client forgets it, and on a hub says
  hello again by name, for the menu. Any other refusal (another protocol) leaves the token for later.
- `welcome`: protocol version, your seat, the players, the game's cards (as above), and its
  setup: the kingdom, the cards chosen for extra piles (Bane) and whether it's with Colonies.
  Also the bots' seats (`bots`, added without a new protocol version: a client that doesn't know
  it takes every other player for a person). Sent as the game starts, and again on a resume.
- `waiting`: the game is waiting for another player, by seat, to decide something. Sent to every
  other remote player each time one is asked something, after the events up to then, so while
  one player thinks, everyone else sees what has happened and who they're waiting for. Not for
  bots, which answer at once. A player who comes back is told too.
- `events`: what just happened, as this player saw it: each event's data (`EventData`), with
  hidden cards left out (see "What the engine needs first"). No text: clients word the log (protocol 15).
- `question`: a numbered question: for whom (a seat: someone else's during a turn you control),
  its prompt, how many Coffers could be spent instead, how much Debt could be paid off instead
  (`debt`, protocol 7), what's asked (`ask`, below), and a fresh
  `view`, since the console shows the status with every question anyway, so a client never has
  to ask for it.
- `rejected`: a reply couldn't be used (an id that isn't an option, too many cards, the wrong
  kind, an old question's number), with why. The question still stands: it isn't sent again, so
  the client just answers it again.
- `undone`: the game went back, as a player asked (`undo`, below), who's in `by`. For the player
  who asked, `question` is the question gone back to, asked next; for the others, the number
  their next question will have, and their answers from there on are taken back. Also how many
  of the game's events still stand. The events after those come again as they happen, so a
  client counting events to show none twice counts from there.
- `gameOver`: the result as data, the same for every player (protocol 28; it was worded lines until
  then): `turns`, the seats of the `winners` (`winnersOf`), and each seat's `results` (in seat
  order): `score`, `sources` (`name`, `kind` of "card", "landmark" or "vpTokens", `count`, `each`:
  from `Game.scoreSources`) and `deck` (card names, one for each card). The Python client words it
  (`result.py`: the box, the score columns, the sources table, painted); the Kotlin `resultLines`
  stays for the demo and the log files.

From the client (`ClientMessage`): first a `hello`, with the protocol version it speaks and a
name to join with, or the token from `seated` to come back. On a hub, then `createGame`, with
the settings (`GameSettings`, the words `serve`'s options take: `{"cards": ["smithy"], "bots":
["big"]}`), which creates a game and joins it, or `joinGame`, with a game's number. Then replies, each named for its
shape and with the question's number, so a reply that crossed with a newer question is
rejected, not applied to the wrong one: `cards` (ids), `option` (an index), `options` (indexes),
`yesNo`, `name` (a card's name), and `spendCoffers` (how many, which is `Answer.SpendCoffers`:
the engine then asks again, so a new question with a new number follows), and `payOffDebt` (how
much, `Answer.PayOffDebt`, the same way; protocol 7). And `undo`, with the
number of a question the player answered: go back to it (below), sent at a question or between
them. Each question has its `timeline` (0, and one more with each undo), and a reply says it back
(left out, it's 0), so a reply to a question an undo took away is dropped (protocol 5). And `give`, a
cheat (below), with a seat and a card's name; the `welcome` says whether cheats are on
(`cheats`), and a cheat is the event `given`. And `endGame`, the other cheat (below): no fields
beyond the question's; its event is `endedByCheat`.

How each `Decider` call is asked and answered:

| Call | `ask` | What it holds | Reply |
| --- | --- | --- | --- |
| `chooseCards` | `cards` | `purpose`, cards (id, name, cost now, zone), `min`, `max`, `optional`, `subject`, `rule` | `cards` |
| `chooseOption` | `option` | labels, `subject` | `option` |
| `chooseOptions` | `options` | labels, `count`, `subject` | `options` |
| `confirm` | `yesNo` | `purpose`, the card it's about | `yesNo` |
| `chooseAmount` | `amount` | `least`, `most`, `canPass`, `subject` | `amount`: a number, or null to pass |
| `choosePayment` | `payment` | the most `coins` and `potions`, `subject` | `payment`: `coins`, `potions` |
| `nameCard` | `name` | why, about whom, suggested card names | `name`: any card's, any case |
| `orderCards` | `order` | the cards | `cards`: all their ids, top first |

An `Option.value` (an enum constant, a pile) stays on the server: the client answers by index.
Types aren't sent with each card offered: the `welcome` has them, and the `view`'s `typesNow`
what's different for now. Types go by name, since every copy of a card has the same ones.

Protocol 3 added `typesNow` and made the `welcome`'s costs and types the lasting ones (before,
the costs and types right then). Protocol 11 made `amount` a range answered with a number (it was
labels answered by index) and added `payment` for overpaying.

**A choice's rule** (protocol 4). A card question offers the cards where they are, so a graphical
client can have them clicked on the table rather than picked from a list. When the cards chosen
must also be something together, the question says so in `rule`, by name, and leaves it out when
there's nothing more: `"differentNames"` is no two with the same name (Pilgrimage, which offers
every card in play, all three Golds; once one is picked, a client can dim the other two). It's
part of what makes a reply legal, like `min` and `max`: the server rejects a reply that breaks it,
and the text clients check it as it's typed. In the engine it's `CardChoice.rule`, a `CardRule`,
data rather than a check in code so that every decider can follow it (a bot takes one copy of
each name); `CardRule.mostOf` lowers `max` to what the options allow. A rule the Python client
doesn't know it leaves to the server. Set aside for now: Quest as one choice of cards (1 Attack,
2 Curses or 6 cards), which would need a rule of alternatives.

An example, a Chapel:

```json
{"type": "question", "id": 12, "player": 0, "prompt": "Trash up to 4 cards from your hand",
 "coffers": 0,
 "ask": {"type": "cards", "purpose": "TRASH", "min": 0, "max": 4, "optional": false,
         "options": [{"id": 31, "name": "Copper", "cost": {"coins": 0}, "zone": {"kind": "HAND", "name": "hand", "owner": 0}},
                     {"id": 35, "name": "Estate", "cost": {"coins": 2}, "zone": {"kind": "HAND", "name": "hand", "owner": 0}}]},
 "view": {"…": "…"}}
{"type": "cards", "question": 12, "cards": [31, 35]}
```

### The view

What the console's `status` and `supply` show, for one viewer (and with no viewer, for someone
watching): whose turn it is, its phase, Actions, Buys, $ and Potions, and whether +Actions are
ignored (Snowy Village); your hand, and every card you have; each player's play area, deck and
discard pile sizes, the discard pile's top card, hand size, mats and set-aside cards (face-down
ones as a count, except your own), VP tokens, Coffers, Debt and score; the Supply and the piles
outside it (with what's in those), with costs as they are now, sizes and tokens; the trash; and
what's in effect (`inEffect`). Cards out for the moment, while someone decides what to do with
them, are in it too, as zones of kind `MOMENTARY` named for what's happening ("looking at",
"revealed", "set aside" by Library): their cards for whoever may see them, else how many. It's built by the server each time, as `playerView(game, sight)`
(in `remote/Encoding.kt`), so it can't hold more than that player may know: another player's
hand is only a size, and deck and discard pile sizes go only to their owner.

### What the engine needs first

Hiding cards in the log's *text* isn't enough once the data is sent too: the events themselves
must be cut down for each viewer, by the rules in "The log: what each player sees" above. So that
plan comes first, as data: a visibility on zones, and a step that turns an event into what one
viewer may know of it ("Bob draws 2 cards", no names, no ids). A client then words those
cut-down events, so it can't say more than the player saw. Done: `Sight`; `RemoteDecider` has one,
and sends the data it makes.

### The server's parts

- `RemoteDecider` (done), a `Decider` for one seat: it sends the events since the last
  question, then each call becomes a `question`, and it suspends until a reply to that number
  arrives (a channel). `remote/Questions.kt` says how each kind of question is asked and turns
  the reply back into cards and options, checking it the way the engine's `require`s would, so
  a bad reply is `rejected` rather than throwing inside the game. `start` sends the `welcome`
  and `finish` the `gameOver`.
- `playerView`, the events as data, and the message classes (done).
- `GameServer` (done), which hosts one game: it takes connections, checks each one's hello, and
  hands it to the game, a `GameRoom`, which seats each player, and once they're all there, seats them with the bots in a random order and plays. Each
  player's decider talks through channels; a pump passes what it sends on to the player's
  connection, or drops it while they have none. On a resume (a hello with the token),
  `RemoteDecider.replay` sends the `welcome`, the events so far and the question waiting again:
  the game was simply waiting the whole time. A hello with a token while the old connection is
  still open replaces it, which also covers a connection that died without either end noticing.
  A player who leaves before the game starts gives up their place.
- The server, and each game in it, runs in a lane of its own, one coroutine at a time, so
  nothing needs a lock: only the socket reads and writes, which hold up a thread while they wait,
  go to `Dispatchers.IO`. (It all ran on `runBlocking`'s one thread at first: see "Many games on
  one server", step 2.)
- The transport: plain TCP, a line of JSON per message. Nothing extra on either side (Python's
  `socket` and `json` will do), and `ncat` can talk to it by hand. A browser can't open a plain
  socket, so a web page will need a WebSocket endpoint as well: the same messages, a line each
  becoming a frame each, beside the TCP one.
- `dominion serve` sets the game up from the same options as a console game, plus `--players`
  (how many connect), `--bot` (bots to add) and `--port`, and logs it as a spectator sees it.

**Testing it without a network.** `ProtocolRoundTripTest` plays bot games over every kingdom
card with each bot's every decision sent through the protocol: the question and the events are
written to JSON and read back, the bot answers, and its answer goes through JSON and back
through the question's reader, which must give the bot's answer again. The test checks that
every kind of question came up, and that no player's view holds another's deck size. Every
event kind comes up too, except the Embargo and Pirate Ship tokens, which these games happen
not to produce. `RemoteDeciderTest` covers the channels themselves: the order of messages, each kind of
rejection, Coffers and naming a card. Then the network is only a thin layer on top.
`GameServerTest` plays it over real sockets on this machine, with clients that answer every
question at random, among the answers that fit: none is rejected, and the engine takes them all.
It also covers resuming, the lobby, and each refusal.

### In order

1. Zone visibility and cut-down events (the log plan above), with the console using them.
   Done: `Visibility`, `Sight` and `GameEvent.UnseenMove`.
2. Message classes, `PlayerView` and `RemoteDecider`, with the bot-through-the-protocol tests.
   Done: `remote/`.
3. The server: a `dominion serve` command that seats remote players and bots in one game, set
   up from the command line as now. Done: `GameServer`, over plain TCP for now.
4. The Python client. Done: the `client/dominion` package, which plays like the console game.
5. Many games on one server: see below.

### Many games on one server

The plan: one long-running server that people connect to, to create a game (for people, or
against bots), join one that's waiting, or come back to theirs. In steps:

1. Split the server: a front door that owns the socket, takes connections and reads the hello,
   and a room per game that's handed connections. Done: `GameServer` is the front door, still
   with one room, set up from the command line, so `dominion serve` and its tests are as they
   were; `GameRoom` is the game (the lobby, seating, resuming, undo, cheats); `Connection` is in
   a file of its own, `internal`, since both use it.
2. Threads: each room's coroutines on a single-threaded lane of its own
   (`Dispatchers.Default.limitedParallelism(1)`), so a game still needs no locks while games run
   side by side; the front door's list of games on a lane of its own too. Done: `GameRoom.run`
   and `talkTo` move onto the room's lane, wherever they're called from, and `GameServer.run`
   onto the server's. A game that fails tells its players (an `error`) and the host, and the
   server throws what it failed with once that has been written. `GameServerTest` plays two
   games at once, one held up by a bot that waits on the other's end, and a game that fails.
   Step 4 took it on, for several rooms: each runs under a supervisor, so one failing doesn't
   stop the server, and a failed room is dropped, so its tokens are refused.
3. Game settings as data (`GameSettings`: cards, expansions, colonies, shelters, seed, people,
   bots, cheats, undo), which `serve` builds from its options too, and which a client sends to
   create a game. A bad card name is a refusal, not a usage error. Done (undo came later, below):
   `remote/GameSettings.kt`, serializable, with names as words typed on the command line
   (`SetupOptions.settings()` makes them from `serve`'s options). `prepare()` checks them and
   gives a `PreparedGame`: the seed, the kingdom dealt (`Setup`), the bots' seats, and
   `newRandom`, which deals the setup again so an undo's replay gets the same numbers. Settings
   that can't make a game throw `BadSettings`, with the reason; `serve` makes that a usage error.
   The setup code `dominion` and `serve` share (`Setup`, `setUp`, `Pool`, `BotKind`) moved there
   from `Main.kt`. The undo setting (`undo`, below) came with undo by permission.
4. The front door's menu, in the protocol: list the games (kept up to date), create one, join
   one; a token names a game as well as a seat, so a dropped player comes straight back to it.
   A game against bots starts the moment its one person is seated. The protocol version goes up.
   Done, as a second front door, `GameHub` (`dominion hub`), so `serve`, which `play` and `host`
   run, is as it was. (`main` could make the hub the default, now that the Kotlin console is
   retired; for now plain `dominion` says to play with the Python client.)
   Protocol 6: `games`, `createGame`, `joinGame` (see the protocol, above). The hub has its own
   lane, with its list of games and the connections choosing one, and starts each game's room
   in a `supervisorScope`; a room tells it when its people come and go, the game starts or it
   ends (`RoomState`, sent through a channel onto the hub's lane), and the list goes to everyone
   choosing. A room that refuses a connection (`talkTo` gives false) leaves it open, so the hub
   keeps the person at the list. Taking connections and reading the hello are shared by the two
   front doors (`Door`, `Connection.receiveHello`). Dropped: a game once it's over or has failed,
   and one that hasn't started when everyone in it has left (also its creator turned away, as a
   bot has their name). Each game is logged as `serve` logs its one, headed with its number and
   creator. `GameHubTest` covers a game against a bot, joining and the list as it changes,
   refused settings, tokens among several games, a failing game beside another, and dropping.
   Not yet: a game whose people have all lost the connection waits forever (step 6).
5. The Python client's menu before the game, in `main.py`, with `play`'s words for creating one.
   Done, in `menu.py` (reading what's typed, and showing the games) and `Client.choose_game`,
   so the same client plays on `serve` and on a hub, telling them apart by what answers its
   hello. `new` takes `play`'s and `host`'s words: a number of people first (1, against the
   balanced bot unless `-b` names others), then `serve`'s options (`-c`, `-b`, `-s`, `--seed`,
   `-C`, `--shelters`, `-p`, `--cheat`). `join 1`, or just `1`, joins; a game not listed or
   started is caught before it's sent. Lists that come while a choice is on its way aren't
   shown (its answer comes next); one that changes while the person types is noted where they
   type, and Enter shows it. A token goes straight back to its game, as before. Tests: what's
   typed, and sessions against a fake hub, in `client/tests/test_menu.py`. Not done: dealing
   again before playing, as `play` offers (the game is created as it's chosen).
6. Rooms' lifetimes (forming, playing, over; dropped a while after they end, or once everyone
   has been gone long enough), limits on games, and a limit on a line's length. Done, in the
   hub: a room tells it how many of its people are connected (`RoomState.connected`), and once
   a game being played has none, a timer starts (`--abandon-after`, 30 minutes), which someone
   coming back stops; when it runs out, the game is ended and dropped, and its log says so. A
   game that's over leaves the list, but is kept for 10 minutes: a token for it gets `seated`,
   the `welcome`, the events and the result, and the connection is closed
   (`RemoteDecider.ended`). Creating a game past `--max-games` (50; games over don't count) is
   refused. A client's line is read a character at a time, up to `MAX_LINE` (16K characters):
   a longer one gets an `error`, and the connection is closed, so nothing can make the server
   keep an endless line. `serve` is as it was, but for the line limit: its one game ends the
   server when it's over, and waits as long as it takes for its players.

Decided along the way:

- **Leaving a game goes back to the menu.** (Protocol 49.) `quit`, Ctrl+C twice, leaving the lobby and
  the end of the game used to end the client, to be started again for another game. On a hub they now go
  back to its menu; only leaving that (or the end of input) ends the client, or a server that can't be
  reached. The client closes the connection and says hello again by name, so the server has nothing new
  to do for a player who leaves, and it forgets everything of the game (`Client.start_afresh`). The
  games it left that go on (`left_games`) are marked in the list, and `join` goes back to one: a hello with its
  token, which the hub takes at the menu too. The rejoin file is written when the game starts, not when seated:
  leaving the lobby gives up the place, and an unstarted game that everyone leaves is dropped, so a token for one led
  nowhere, and the client, started again, was refused and stopped. A game hosted alone (`serve`,
  `play`, `host`) has no menu, so leaving it ends the client as before.
- **A game against bots can be ended for good.** (Protocol 44.) Leaving a game keeps it for
  coming back to, and the client comes back to it by itself (the rejoin file), so there had to be
  a way to be done with one. `quit`, in a game whose only person is you, asks whether to end it for
  good; yes sends `abandon`, and the room stops the game where it is and sends everyone the result
  as it stands (`gameOver`, with `endedBy`: the client says who ended it, and names no winner). The
  game is then over like any other: its save file goes, it's off the list, its token gives only the
  result, and the client removes its rejoin file. Not in a game with other people, who'd be left with
  nothing: resigning, or a bot taking over a seat, would be for that, and isn't done.
- **Undo is a setting of each game: free, majority or unanimous.** Done (protocol 13):
  `GameSettings.undo` (`UndoRule`), `serve --undo`, the menu's `new 3 -u majority`, shown in the
  welcome and the list of games. Free is as before: anyone goes back at any time, taking back
  everyone's moves since. Otherwise the other people are asked first: majority is more than half
  of the people, the one asking counting as a yes (with 3, one other; with 4 or 5, two), and
  unanimous is everyone. With 2 people they're the same. Bots have no say, so a game for one
  person against bots never asks.
  - The game doesn't stop for a vote: nothing is taken back until it passes, and if it does, it
    goes back to the same point whatever happened meanwhile. Each person is told
    (`undoRequest`) who asks, the turn it goes back to, and how many of their own replies it takes
    back, and votes with `undoVote`. It's decided as soon as it can be: done (the usual `undone`)
    once enough allow it, refused (`undoRefused`, with who refused) once too many refuse for it to
    pass, or after two minutes with no decision. People who aren't connected can't vote, but are
    sent the request when they come back. One request at a time; a request made while an
    allowed undo is about to be done lapses, since it was for a question in the game before it.
  - No exemption for undos within your own turn: seeing your draw and going back is the abuse
    this is for.
  - In the Python client, `+` (or `allow`) and `-` (or `refuse`) vote, at any prompt, a
    question's included: symbols, since no card name or number is one. A request that comes while
    the person is at a question is shown under it, and the question still stands; one that comes
    while they're waiting gets a prompt of its own at once. The one asking from a question is
    asked it again while the others decide.
- **The log is worded by the client** (protocol 14). The Python client no longer prints the `text` that
  comes with each event: `events.py`'s `EventRenderer` words the event data itself, a port of
  `EventFormatter` (the same state: draws and looks worded at the `drew`/`lookedAt` after their moves,
  Clean-up's discards and draw left out, a bought card's gain folded into the buy, "You" against names), so
  card names can be colored by type (`Screen.paint`, from the welcome's `CardBook`) and amounts follow
  `--symbols`. Why: a graphical client has to word events from the data anyway, and the data is what
  carries the structure (which card, from which zone to which); text has to be searched for names.
  - The data gained what the wording needed and it lacked, all added with defaults: `Move.fromTop`,
    `ZoneRef.faceDown` (a face-down mat from a public one, and a face-up set-aside zone from Haven's),
    `LaterAbilityResolved.eachTurn`, and `PileTokenMoved.label`. Zones are named from their kind and
    owner (`ZoneRef`), as `Zone.describe` does. The protocol went up to 14 so a new client and an old
    server, or the other way, say so, not word things wrongly.
  - Checked once by playing bot games over every kingdom card, 3 players, and comparing the Python
    wording of each event, for each seat's view, with the text the server sent: all 183,774 events
    (60,117 with a line, the rest without, so the suppressions too) came out the same. Kinds the bots
    never made (a cheat, the Embargo, Estate and Pirate Ship tokens, returning to the Action phase)
    have their own tests (`test_events.py`), and the tests there check what is shown, not its wording.
  - The log files are done: `GameLog` writes `LogLines`, a line for each event made from that event alone
    (a move as `Copper#12: Alice's play -> Alice's discard pile [DISCARD]`), with nothing hidden and
    nothing batched or left out but the move into play, which the `Played` event says already. The
    header says so, since these files now show hidden cards. `undone` no longer replays anything into
    a formatter. `GameLog`'s unused `viewerSeat` option went.
  - The demo prints the same lines, and the card tests that checked the log's wording now check the
    events (a typed `GameEvent` in `game.log`, or for what a player sees of one, `Sight`), so
    nothing used the formatter but the server's `text`. That's gone (protocol 15: `SeenEvent` is just
    the event's data), with `EventFormatter`, its test, `joinBonuses` and `collapseRepeats`. The wording
    is the Python client's alone, and a web client would word the data its own way.
- **Saving games.** A game is its settings, its seed and the replies taken, everyone's, in order:
  playing it again from those gives the game as it was (which is how undo already works). So a
  server can save each game as that, as it goes, and bring games back after a restart by
  replaying them. Done, for the hub (`remote/SavedGames.kt`, `--save-dir`, by default
  `~/dominion-saves`): a file per game, a line of JSON each, appended as it happens. A header as
  the game starts (its number, who created it, the settings with the seed filled in, the setup as
  it's described, and the people with their tokens, in the order they joined), then each reply a
  person gives (`RemoteDecider`'s `taken`, not replayed ones), with whose it is, and `undo` lines.
  A reply's place in the file is its place among everyone's (`ReplyOrder`), so an undo is just
  "the replies stop at place N", and reading the file applies it. Bots' decisions aren't saved:
  they decide the same again, as for an undo. When the hub starts, each file is read, its settings
  prepared, and the game played again (`GameRoom`'s `restored`: the people are in the room from
  the start, unconnected, and their deciders replay their replies) to the question it waited on,
  where its people come back with their tokens; nobody coming back ends it after
  `--abandon-after`, like any game everyone has left. The setup is compared with the saved one, so
  a game the server's cards no longer deal the same way (new cards in the random pool, say) isn't
  replayed into a different game: its file is renamed (`.changed`), as is one that can't be read,
  or whose game fails (`.failed`). A file is deleted when its game is over, dropped or abandoned,
  and kept when the hub stops. A last line cut short (the server stopped mid-write) is left out:
  that reply is asked for again. `serve` doesn't save: its one game is the server's lifetime.
- **A name is one word.** Card, Event, Landmark and expansion names in settings are a word each,
  as typed (`throneroom`, `ThroneRoom`) or as printed (`"Throne Room"`, one item in JSON or in
  quotes): case, spaces and punctuation are dropped before matching, and a start that only one
  name has is enough. So the command line and the JSON are the same list, one name per item (protocol 12), and
  a client can send real names without imitating typing. Before, words were joined to find names
  with spaces in them, which only the server's parser could do. Names typed as several words
  (`throne room`) are refused, saying to write them as one, rather than read as something else
  (`grand market` would be Grand Market, by its start, and Market). A test checks no two names
  are the same as one word.
- **The creator chooses the kingdom** (protocol 31, `GameSettings.reroll`, `serve --reroll`). Before,
  only `dominion_local` could deal another kingdom, by stopping its server and starting one with a new
  seed, and scraping the kingdom from its output; a hub's game began the moment it was full. Now a game
  with `reroll` doesn't start when full: the lobby message carries the kingdom dealt (`SetupInfo`, the
  Welcome's setup fields and the seed) and the creator, the first to join. The creator sends `start` or
  `reroll`; everyone else gets an error for either, and nobody joins a full game that hasn't started.
  At first they could `start` only once everyone was here, so they were shown a random kingdom and could
  do nothing about it, while others decided from it whether to join. Since protocol 49 they're asked as
  soon as they create the game, others joining meanwhile; `start` makes the kingdom `settled`, for good, and
  the game starts once that's so and everyone is here, whichever comes last. If the creator leaves
  before that, the next to have joined is asked. A `Dealing` (in `GameSettings.kt`) holds the `PreparedGame` as it is now: the room
  asks it for another, and the game, the log and the save file's header read it only when the game starts
  (the log moved to then too: its name has the seed), so an undo replays the kingdom last dealt. A fixed
  `seed` deals one kingdom, so a reroll is refused (and `serve` won't take both); the Python menu's `new`
  sets `reroll` unless given `--seed`, and `play`/`host` pass `--reroll` to their server. A game brought back
  from a save never reviews, and the others (tests, `serve` without it) start when full, as before. The
  one thing the client lacks is a vote: only the creator chooses, while the others wait.
- **The Kotlin console is retired**, now that the Python client is the standard. Done:
  `ConsoleDecider` and its tests are gone; plain `dominion` says to play with the Python client,
  and `--name`, which only it used, went with it. What it shared stays in `cli/` (event text,
  summaries, setup, logs, results), and `isMomentary` moved to `Encoding.kt`, its one user. The
  demo, bots playing bots, stays. The engine is still played without JSON by the bots and by
  every card test's scripted deciders, and the server's tests have `TestClient`, over sockets.
  Its tests that weren't about typing were checked against the remote ones first (Coffers at a
  question: `RemoteDeciderTest`).

### The Python client

Standard library only, so it's copied to another machine and run with nothing but Python. It started as one
`dominion.py`, and was split into a package once it passed 1,400 lines, with autoplay
settings still to come. It was sent as one file for a while, `dominion.pyz` (a zip of the package that Python
runs, the standard library's `zipapp`); now it's a folder, zipped (`client/make_package.py`): `Dominion.bat`,
`README.txt` and the package, from `client/package/` and the package itself. A folder because the download is a
zip anyway: the code can be read, and an error names a file there. `Dominion.bat`
runs the package beside it (`dominion\__main__.py`; the Python launcher, `py -3`, if it's there), after checking for Python 3.12,
and waits before closing when it was double-clicked (`%CMDCMDLINE%` names it then). In the client folder,
`python -m dominion` runs the package the same way.

**What's kept in the client's folder**, the one with the package in it, wherever the client is started from:
`settings.toml`, the player's settings, and `rejoin.json`, the way back to a game. The download has
neither, so a new version unzipped over an old one keeps them. (They were `dominion.toml` and
`dominion-rejoin.json`, too like the `dominion` package and `Dominion.bat` beside them: the client
gives files with the old names the new ones when it starts, `move_old_files` in `main.py`, as an
update keeps them but the new client wouldn't read them.) The first time the client runs with no name, it
asks one; and with no server given, kept or in the rejoin file, whatever else is given (`--name`, `--token`), it
asks that, Enter for this machine's, which it keeps too, so it isn't asked again; and writes the file, made then as a copy of the package's
`defaults.toml` (`settings.py`). Python
reads TOML but doesn't write it, so each is written by changing only its line, or the one with it turned off (or adding it at the top,
before any table), which leaves the rest, notes too, as it was. The name is the player's, all game and the next:
`--name` gives another for one game, without keeping it. The file can name a server, joined when none is given;
and a download can come with one (`make_package.py --server`, put in `dominion/defaults.toml`), which the
player's own file overrides, and which a new download replaces, since it's the download's and not the player's: so
the copy that starts the player's file has the defaults' name and server turned off.
**The default port** (1869) is `DEFAULT_PORT`, once for each side: in `Connection.kt`, and in the client's
`messages.py`, used everywhere else on its side (the README says it in words too). A copy of the client sent out
before keeps its own default, so an address for friends should have its port in it.
A name is 15 characters at most (`MAX_NAME_LENGTH`, in `Messages.kt` and `settings.py`): the client asks again
for a longer one, and the server (`serve` and the hub) refuses one, so another client can't send one either. The modules, each using
only ones before it: `messages`, `parsing` (what's typed), `screen` (how things are shown, and
`CardBook`), `autoplay` (below), `menu` (a hub's games, and creating or joining one),
`connection`, `client` (`Client`), `main` (the command line and reconnecting).

It does what
`ConsoleDecider` (since retired) did, from the messages alone: the same prompts, hints, input rules and
messages ("sil" for Silver, "copper copper", Enter, `all`, `done`, `coffers 2`), the same status
lines, and the `help`, `cards`, `details`, `supply` and `status` commands, plus `trash` and
`debt` (pay off Debt: `debt 2`, or alone all it can, which the console doesn't have). (`details`
adds to each card a question lists what it does, as `cards` says it, in a column after the longest
option, measured as printed: no color codes, an emoji two columns.) It answers questions
with no real choice itself, as the console does, and checks what's typed before sending it, so
the server's `rejected` should only come from a client that's out of step with the server.

It lists cards by type and cost as the console does, from the types and printed costs in the
`welcome` (Bridge's changes don't reorder a hand), with the types the latest view's `typesNow`
says are different for now (an Estate under Inheritance is listed with the Actions). After a dropped connection it
tries to get back in for a minute with its token, and skips the events in the replay it has
already shown. `quit` just leaves: the game waits, and the token brings the player back.

Its tests (`client/tests`, a test module for each of the package's, run with `python -m unittest`
in the client folder) check the messages and the input rules, and whole sessions against a fake
server on a real socket: a game, a rejected reply, Coffers, a dropped connection, a refused
hello, and quitting. One makes the download and runs it from another folder.

It waits for the server in half-second slices, not one blocking read: on Windows, Ctrl+C can't
interrupt a read from a socket, so it did nothing until the next message came. Since a file from
`socket.makefile` can't be read again after a timeout, `Connection` splits the lines itself.

It prints the kingdom at the start, as the console does, and "Waiting for Bob..." when the
game waits for someone else: once while the same player keeps deciding, and again on a new
turn or after a question of its own. When the person is asked something after the game has
waited for someone else, it rings the terminal's bell (`\a`), so a player who looked away
notices their go has come. The first question of the game rings it too (they may have waited
in the lobby), unless everyone else is a bot (the welcome's `bots`), but not the first after
coming back. A question autoplay answers doesn't ring it, and leaves it for the next one the
person is asked. A game against bots never waits (`waiting` isn't sent for bots), so it never
rings there. Before the game, it rings only for a creator still choosing the kingdom once everyone has joined, since then
they keep everyone waiting.

What the Kotlin console had and this doesn't: saving its own log file (the server saves one, as
someone watching sees the game).

The Python client is the only console client: the Kotlin console (`ConsoleDecider`) is retired.

**The local game** (`dominion_local/local.py`, `play` in the console `console.bat` opens): one
command plays against a bot on this machine, as the Kotlin console's `main` did. It builds the
project with Gradle if anything it's built from changed (below; `--build` builds anyway, and
`--no-build` never), then starts
`dominion serve --players 1 --bot balanced --port 0 --stop-when-input-closes`, passing on the
options it doesn't know itself (`--cards`, `--seed`, ...). It reads the server's output up to
"Waiting for 1 player on port N", shows what came before (the title, with the seed, and the
kingdom), and asks whether to play that kingdom: r starts another server for another kingdom,
which is quicker than quitting and starting again. Not with `--seed`, which would deal the same
one. Then it connects as `main` does, but with nothing to come back to: the server stops when the
player leaves, so there's no "come back with --token", and no waiting to reconnect.

- The server is a process of its own, not a thread: it's a JVM. Stopping it is the server's job:
  with `--stop-when-input-closes`, a daemon thread reads its standard input and ends the program
  when it closes. The launcher holds that input open and closes it to stop the server; if the
  launcher dies, the operating system closes it. That works on Windows, where ending the start
  script (`dominion.bat`) would leave Java running; `taskkill /T` is only the fallback.
- The server is started in a process group of its own, so the console's Ctrl+C reaches only the
  launcher, and the start script doesn't ask "Terminate batch job (Y/N)?" over the game.
- Its output is read to the end in a thread, keeping the last lines to show if the game fails: a
  pipe nobody reads fills, and then the server would wait on it forever.
- Java's output is UTF-8 there (`DOMINION_OPTS=-Dstdout.encoding=UTF-8`), whatever the console's
  code page.
- Whether to build is judged by the files' times rather than by running Gradle, which would
  judge the same but takes a second or two to find out, and several when its daemon isn't
  running. After each build, the launcher writes `build/local-game-built`, with the time the
  build started (a change made while it ran may not be in it). It builds again when the start
  script or that file is missing, or anything in `src/main`, the Gradle files or `gradle/`
  changed after that time. A file added or removed changes its folder's time, so that counts too.
  What this misses: a file put back with an older time (copied with its times kept), and
  building from elsewhere (`update.cmd`, the IDE), after which the launcher still runs Gradle
  once, which then does nothing. `--build` covers the first.
- `console.bat`, in the root folder, opens a console where `play` runs it: a `doskey` alias for
  `python -m dominion_local.local`, with `dominion/client` on `PYTHONPATH` so that works from
  any folder. An alias rather than a script: a `.cmd` gets "Terminate batch job (Y/N)?" from cmd
  after a Ctrl+C, and a `.py` file can't be run by its name alone.

**Autoplay** (`dominion/autoplay.py`), as dominion.games has it: the client answers some
questions itself, each kind only if the player turns it on, so the engine keeps offering every
legal choice and a player who wants them all still gets asked. There will be many settings, so
they're in a file, not on the command line: `settings.toml` in the client's folder (the one with
the package in it), read with the standard library's `tomllib`,
under `[autoplay]`, each a name and true or false. What it doesn't say, `defaults.toml` in the package
does: a real TOML file, with every setting spelled out, read first, which a new `settings.toml` is a copy
of (Python reads TOML but can't write it, so it's a file, not made in code). A setting or table it doesn't
know, or a value that isn't true or false, is said at the start and left off; the rest still
count. The `autoplay` command turns them all off for now, so the person takes full control and
is asked everything, and again turns them back on, as `details` switches; either way it lists
the settings and the file (with none on, it only lists them). An answer autoplay gave
that the server rejects is asked of the person, so it can't loop.

**Manual mode, for one decision.** An answer with `-m` (or `--manual`) in it, anywhere ("2 -m"), turns
autoplay off until a question the person would be asked anyway: every question autoplay would have answered
meanwhile is asked instead, said so, and the first one it wouldn't have ends it. It's for a decision whose
consequences a setting can't see coming: Ironworks a Silver for the $, then exchange it for a Changeling,
which `changeling` would otherwise decline. Going back to a question by undo puts manual mode back as it was
when that question was asked (`Client.manual_before`): undoing the answer that said `-m` takes manual mode back
with it, and going back to a question asked in manual mode keeps it on. A flag, not a word: a dash can't start a card's name or a
number, so it can't be read as part of the answer, whatever cards are added; the menu's options are dashes too.

- `treasures` is the one setting that isn't true or false but a list of card names: the Treasures
  Enter plays when playing Treasures, in the list's order, and any other is played by naming it. The
  defaults name only the basic Treasures (Copper, Silver, Gold, Platinum, Potion), so a Treasure with a
  cost or a choice (Spoils, Cursed Gold, Bank, Crown) is the player's to name. A player can add one, in
  the place it should be played: Crown first, to find a Treasure in hand. The card names are in the
  settings, none in the Python. With no list at all (no defaults file), Enter plays them all. It only says what
  Enter means, so the `autoplay` command's "all off" doesn't touch it, and it's read in
  `parse_cards`, not answered as a question.
- `coin-of-the-realm`: asked only whether to call Coin of the Realm (copies of it alone), the
  client says no unless it could help now: your Action phase, no Actions left, +Actions not
  ignored (Snowy Village), and an Action in hand by its types now (`typesNow`: an Estate under
  Inheritance). It's still asked between Throne Room's two plays, whose second needs no Action:
  the question doesn't say it's inside a Throne Room, and asking a few times more there was
  judged fine. Not when Royal Carriage is offered too: that's a real choice.
- `changeling`: asked whether to exchange a card you gained for a Changeling, the client says no if you
  could have picked a Changeling instead. That's judged from the question you answered, not worked out: the
  client remembers your last pick from the Supply (`SupplyPick`, noted as `Client.reply` makes the reply: the
  cards picked, by id, what the question offered, what asked, and the turn), and a Changeling among its options
  means the server, which applies every cost and limit, let you take one. So a buy you could afford a Changeling
  with, or a Workshop gain, isn't asked about; Bureaucrat's Silver, with no pick, is (the card's id isn't the
  pick's). Still asked if the pick was for a card that `changeling-ask` names (a list setting, like
  `treasures`; by default Ironworks, Horn of Plenty and Replace): they do something for the gained card's types,
  which an exchange keeps, so a Silver for the $ and then a Changeling can be worth it. Where the exchange would be
  declined and comes in a response window with other abilities (Tracker's), the window isn't asked either:
  Changeling's goes first (its option keyed as the card, `card` "Changeling", though it's a rule's, not a card's),
  since declining does nothing, and going first leaves the card where the rest find it. Of the "smart ask"
  conditions dominion.games has, the others are left out for now: another effect set off by the buy or gain
  (which the log's tree could tell), Debt or an Embargo token on either pile (only the pile notes' words say
  it), a card not gained to the discard pile (which mostly matters for Armory-style gains onto the deck), and
  Exiling (Menagerie isn't in yet).
- `pageant`: asked whether to pay Pageant $1 for +1 Coffers, at the end of the Buy phase, the client says yes:
  $ left then is lost, and a Coffers can be spent later. The one thing that competes for that $ is a Wine
  Merchant on your Tavern mat, discarded at the same time if you have $2 left, so it's still asked when paying
  would leave less than $2 with one there. Where Pageant comes among the window's abilities (with that Wine
  Merchant) is still the player's: choosing Wine Merchant first decides to discard it, and the Wine Merchant drops
  out of the window once Pageant leaves too little for it, as the server looks again after each response.

**What a seed replays.** A seed deals the same kingdom only with the same setup options: naming a
card or an Event takes it out of the shuffle, and `--sets` and `--preview` change what's
shuffled, so the same seed alone deals another kingdom. So each game's title and log give the
seed with the setup options it was given (`seedText`, from `SetupOptions.setupWords`): "seed
372704, with --cards save". Names are shown as they were typed, which read back the same. The
players and bots aren't in it, since the title already says them. A seed the command line didn't give is
any 32-bit number (`newSeed`), negative ones included (typed back as `--seed -5`): it was below a
million, to be short to type, but that left most of `Random`'s starting points out.

**Undo, by replaying.** A player can type `undo` at any question to go
back to the last one they answered (not autoplay), and again for the one before; `undo 3` goes
back three of their answers at once, a single replay. Since undo is by question, it's for the
client to count: it keeps the questions the person answered, and asks for the third last. The server
plays the game again from the start, answering from the player's replies before that question,
and stops there. Saving the game's state and going back to it can't be done at any point: while
a question waits, part of the state is where the card code that asked it has got to (Throne
Room's second play still to come), which is a suspended coroutine's call stack, not data on
`Game`. Replaying rebuilds that by running the same code with the same answers. It's cheap: a
game is a few thousand decisions, and the engine plays bot games in milliseconds. Copies of the
game at the start of each turn, which are only data then, would shorten the replay, but would
need a `copy()` on everything that changes, kept up with every new card; not worth it unless
replaying turns out slow.

- What replays: the seed and setup, and the remote player's replies, as they were sent: replies
  name cards by id, and ids come out the same. `RemoteDecider` keeps every reply it takes
  (`replies`); given some to replay, it answers from them through the same reading as a live
  reply (`Asked.read`), sending nothing, and checks each is for the question it's at. Bots aren't
  recorded: they decide the same again. So the game plays out the same only if nothing in the
  engine depends on an order that isn't fixed; `ReplayRepliesTest` plays every Kingdom card and
  Event, with players answering at random, and checks the replay matches event for event.
- `GameServer.run` takes `newRandom`, which makes the game's random numbers from the seed and
  setup afresh, since one `Random` seats the players and then shuffles. The play loop runs the
  game in a coroutine of its own and `select`s between its end and an undo, which cancels it
  where it waits for the reply and starts the replay.
- When the replies run out, the decider is at the question undone, with the same number: it
  sends `undone` (the question, and the events still standing) and asks it again. The client
  forgets its answers from there on, counts events from there, and asks the person, not
  autoplay, since they answered it themselves the first time.
- The game log keeps to the game it started with, so the replay isn't written twice, until the
  server says the undo is done (`GameLog.undone`): then it writes "(Max undid, back to: …)" and
  goes on with the new game. The lines undone stay above it.
- Undoing after drawing shows what's coming, and since the shuffle is the seed's, it comes
  again: fine for practising against a bot.

**Undo with other people, and out of turn.** At first undo was only for a game against bots: with
other people, it takes back their moves too. It's now for any game, for friends playing together
who can say "hang on, I misclicked" (dominion.games has the others agree to each undo instead; we
might add that if it's ever played with strangers). Everyone is told who undid. And a player can
undo while the game waits for someone else, which matters more with people: a mistake noticed at
once takes back only a little of what the others did since.

- The engine knows nothing of it. Undo is the server's: it already stops the game wherever it
  waits, so it can stop it while it waits for someone other than the player who undoes, and the
  server reads every connection all the time, so an `undo` can come between questions. A refused
  undo is `rejected` for the question being asked, which still stands, or, from a player who's
  being asked nothing, an `error`.
- What replays: every person's replies from before the reply undone. Question numbers are each
  player's own, so they can't say which of two players' replies came first: each decider of a
  game shares a `ReplyOrder`, which numbers every reply taken, everyone's, in the order taken.
  The replay takes the replies in the same order, so they get the same places again. An undo back
  to Ann's reply at place 40 replays, for every seat, its replies from places 0 to 39.
- An undo is checked when it comes, and again when the play loop gets to it, against the
  deciders of the game then: two undos sent at once can both be fine when they come, but the
  first can take back the second's question.
- Each decider is made muted. The undoer's speaks once its replies run out, as before; the other
  people's don't run out first, since all their replies before the one undone were given before
  the question undone was asked. When the undoer's catches up, it tells the others
  (`RemoteDecider.undoneBy`): each counts the events up to then as sent, and sends `undone` with
  who undid (`by`), the number its own next question will have, and the events still standing.
  Its client forgets its answers from that number on.
- A question an undo takes away from someone else may still be answered: their reply was on
  its way, or their client didn't know (the Python client only reads the server between
  questions). With the same number, it could be taken for a different question asked after the
  undo. So each game played is a timeline: 0 at first, and one more with each undo. Every
  question says its `timeline`, a reply says it back, and one from an earlier timeline is dropped
  without a word: the client has been told, or will be, by `undone`. (The timeline and the
  question's number together name a question, but they're kept apart: the number is used on its
  own nearly everywhere, by `undo` and by a replay's checks, and the timeline only to drop stale
  replies.)
- In the Python client, Ctrl+C during the game pauses (`Client.paused`): the person can `undo`,
  look at `cards` or `autoplay`, or `quit`; Enter goes back to the game, and Ctrl+C again leaves,
  as Ctrl+C used to at once. While paused, what the server sends waits in the socket. It's the
  same pause at a question, though every command can be typed there anyway, so that Ctrl+C means
  one thing: a single one never leaves, which matters most in a local game, whose server stops
  when the player leaves, and on Windows, where Ctrl+C is also copy. (It also lets the pause be
  tried in a game against bots, where the game hardly ever waits.) Python raises
  `KeyboardInterrupt` wherever it is when it gets to a Ctrl+C, which can be just after a message
  was taken, losing it; so while a game is played, the client's own Ctrl+C handler raises only
  while the person types, and otherwise notes it: the game's loop pauses for it between waits
  for the server, and if a question comes first, the next prompt pauses at once (`Client.read`).
  So a Ctrl+C just as a question comes pauses at it, where it used to leave.
- The player being asked is told at once when someone else undoes, though their prompt is still
  waiting in `input()`, which can't be stopped (on Windows, not from another thread at all). The
  client reads the server on a thread of its own (`Client.keep_reading`), handing each message
  to the game's loop through a queue, in order. That thread does nothing with them, but one: an
  `undone` from someone else while a question is put to the person, when it says so with the
  bell, and asks them to press Enter to leave the question. It counts the undos it reads, and
  `undo_done` the undos handled; while more are read than handled, the question being answered
  is from before one, and `Client.read` raises `TakenBack` instead of giving what was typed, so
  nothing is sent for it (the server would drop it anyway, by its timeline). The game's loop then
  goes on to the `undone`. A thread reading the keyboard instead would let the prompt itself be
  ended, but a line typed for the old question could then be taken for the next one, and it
  would need a line editor of our own, reading a key at a time; the Enter is the price of `input()`.
- The same thread rings the bell when the person's question comes while they're in the pause
  (one autoplay won't answer: `Client.autoplayed`), and says Enter goes back to the game, since
  the question itself waits until they leave the pause. Showing it then doesn't ring again.
- Not handled: a player whose connection is down when someone undoes isn't sent `undone`, so on
  coming back, their client may skip some events as already shown.

**Cheats, for testing.** `dominion serve --cheat` (and so `play --cheat`) lets any player type
`give me Gold` or `give Bot Chapel` at any question: the top card of that card's pile goes into
the player's hand, or with `-d` (`--deck`), onto their deck. Made to stay out of the engine's way,
as something only for testing:

- It's done instead of answering, as spending Coffers is: `Answer.Give`, beside
  `Answer.SpendCoffers` under `Answer.Instead`, "something done instead of answering, after which
  the question is asked again". The engine's questions handle every `Instead` in one place
  (`PlayerScope.doInstead`), so the question comes again made afresh: a Gold given at "Play
  Treasures" is among the Treasures to play. Villagers, later, would be another `Instead`.
- Only from a pile, Supply or not: the card is one of the game's, moved as any card is
  (`Game.move`), so tracking and what each player sees stay right, the pile gets smaller
  (testing a pile running out works), and the client already knows the card from the `welcome`.
  A card not in the game isn't made up: one in no pile is refused, and `--cards` puts it in. It's
  put into the hand, not gained, so nothing happens on gaining it; the log says "Max cheats: Gold
  into their hand" (`GameEvent.Given`).
- It's a reply like any other, so `RemoteDecider` keeps it with the rest, and an undo replays
  it: taking the top card of a pile uses no random numbers, so the replay goes the same.
- When to give: the engine asks "Play an Action card" only with an Action in hand, so a card
  given at "Play Treasures" comes after the Action phase, and one given in the Buy phase is
  discarded in Clean-up. So `-d` puts it on the deck, where Clean-up draws it into the next hand.
  And with cheats on, each person is asked once before the first turn, with their hand dealt,
  "set up anything first, then Enter to start" (`GameServer.setUpWithCheats`): a question with
  one option, at which they can give cards into their opening hand. It's asked in the game's own
  run, so a replay asks it again and an undo can go back to it. Bots aren't asked. (Always asking
  for an Action, with cheats on, would give a moment every turn, but the engine skips a card
  question with nothing to choose before asking it, and it would be an Enter every turn.)
- What's typed is split into words by hand, not with argparse, which exits on a mistake and
  needs `nargs` for names of several words: `-d` is taken out wherever it is. If more commands
  get flags, an `ArgumentParser` whose `error()` raises the client's `BadInput` would do. Answers
  (`village`, `1 3`) have their own parser, which flags on answers (Ways' `-w`, later) would go in.
- Allowed in any game, with people or bots, but never hidden: the server's title and the log
  say "with cheats on", the client says so when the game starts and on every status line, and
  every cheat is in everyone's log. The server refuses a `give` without `--cheat`.
- The Kotlin console has none of it, as with other new player features.
- `endgame` is the other cheat: it ends the game, to see the end screen. `Answer.EndGame`, another
  `Instead`, sets a flag in `Game` (`endByCheat`) that `isOver` includes, so the game is over
  when the turn being played is, exactly as when the last Province or a third pile goes (the
  turn isn't cut short, so what it does still happens). It's the event `GameEvent.EndedByCheat`,
  in everyone's log, and a reply like `give`, so an undo to before it brings the game back and
  one after it replays it. The server refuses it without `--cheat`.

The same replies with the seed are a whole game's record, so they could also give saving and
resuming without writing out any game state, and watching a game again.

Later, perhaps: a WebSocket endpoint for a web page, spectators, and time limits. (Several
games on one server: done, `dominion hub`, below.)

## Naming: to revisit

Undecided, noted to come back to. Many names are chosen to read as English where they're used
("call-site" or "fluent" naming, as in Smalltalk and Swift's argument labels): a parameter `to`
(`addTokens(1, CommonToken.VP, to = pile)`), a property `what` (`CardPick.what`), `thenGain` (a
`GainLimit` for trading a card in). Kotlin has one name for a parameter, used at the call and in
the body alike, and a property is read as `x.name` far from any sentence, so there such names say
little. Kotlin's own library puts the preposition in the function's name (`copyTo(target)`) and
names parameters and properties for what they hold, booleans aside (`Doubled.yet` reads well).
A possible rule: name a parameter or property for what it holds (`pile`, `spec`, `upgrade`), and
judge the name in the function's body and as `x.name`, not only at the call. Nothing renamed yet.

## Game-wide abilities, one per player: to revisit

Undecided, noted to come back to. A `GameRule.GlobalAbilities` (Footpad's draw, Embargo's and
Trade Route's tokens, Mountain Pass) is said once for each player, with `player` as that player:
Alice's copy watches Alice's gains and she resolves it, Bob's watches his. It fits the rule that
whoever carries out an ability resolves it, for timing (*Basic timing rules*: "the player
actually doing it"), with each `Ability` having one fixed `owner`. And since these are worked out
afresh each time (`Game.abilitiesInEffect`), nothing keeps the copies, so there are none to keep
in step. But a rule reads as one thing, and the split shows once one should end: Mountain Pass,
used once, can't remove itself (`endThisAbility` only works on kept abilities, and would end only
one player's copy), so it keeps a marker extension and a condition that's false from then on.
The alternative: one ability per rule, "whenever anyone gains", whose resolver is the player the
occurrence is about, worked out per occurrence. `Ability.owner` and the window's `SameAbility`
key would change; the window would still give each player their own response. Kept in the
registry (a game-level `forRestOfGame` run from a `GameRule.Setup`), such an ability could end
itself as a whole. Nothing changed yet.

## Early returns in card code: to revisit

Noted to come back to after Renaissance. About 120 early returns in `cards/`; Silos and Piazza are
already `if` blocks. A possible rule:

1. **Keep the early return that binds a result** (`val trashed = trashFromHand(AnyCard) ?: return`,
   then what's done with it). It reads as the card's "if you did", and an `if` would only add a
   null check and nesting. About 90 of them are this, with Hideout, Remodel, Throne Room and
   Improve; so are the labelled ones in lambdas (Warrior, Swindler, Remake, Transmogrify, Jester,
   Mountain Pass, Sewers), where `?.let` is the other way but no clearer.
2. **Use an `if` block when the card's own words are a condition**, written as the card says it,
   not negated: Fear (`hand.size >= 5`), Haunted Castle (`isYourTurn()`), Fortune
   (`!doubled.yet`), Pilgrimage (`turnJourneyTokenOver()`), Mercenary (`== 2` trashed),
   Swashbuckler (`discardPile.isNotEmpty()`), Gladiator ("if they don't" reveal a copy), Encampment
   ("if you don't" reveal). Likewise a guard before a line or two, as Silos was: Research's second
   return, Druid, Gear and Crypt.
3. **Use if/else instead of returning from inside a branch**: Giant (face down +$1, face up the
   rest) and Locusts (Copper or Estate, otherwise a cheaper card).

Left as they are: a guard before a long body (Pillage, Oracle), where wrapping it indents a lot for
little. Nothing changed yet beyond Silos and Piazza.

## Card versions

**Only the current version of a card.** When errata or a new edition changed a card, we implement
the card as it reads now, and not its older version (the Hinterlands 2022 Farmland, not the one
that triggered on buying). Cards a new edition *removed* are a different matter: there is no newer
version of Cache or Embassy, so they're implemented as printed, in each set's "1st edition only"
section. The rules reference gives current texts in its Card Reference, and older ones under
"Previous versions of some cards", which we only read to understand a ruling.

## Rules corner cases

Rules interactions we handle or expect to meet are in [CORNER_CASES.md](CORNER_CASES.md).

## Tracking cards: the "lose track" rule

**How it's modelled (done).** A `Tracked` (game/Card.kt) holds a card and its `Location`: one
continuous stay in a zone. `Game` makes a new `Location` whenever a card moves, is covered on
top of a deck, or is shuffled into one, and `isTrackable` compares by identity. So a card that
leaves and comes back is lost track of, as the rules say ("moved from the expected location and
then moved back again"), and stays lost (example 6 there). It's a move counter in all but name
(the Java version kept a `moveCount`), without a number to compare. Covering a card in the
discard pile makes no new `Location`, per the 2019 errata.

**Where cards are is kept by the game, by `Card.id` (done).** `Game` keeps every card and its
`Location` in lists indexed by `Card.id` (0, 1, 2… in the order cards were made), not on the
card: so all moves go through `Game`'s primitives, a `Card` points at nothing in the game, and a
copy of the game could share its cards. It was a `HashMap<Card, Location>`, but `Card` has no hash
of its own, so going through it (`cardsOf`) came out in an order that changed from run to run,
and the bots' ties with it: the same seed played out differently (`ReplayTest` caught Doctor
naming Copper in one run and Estate in the other). The lists go in creation order, every time.
Collections of cards elsewhere are Kotlin's `mutableMapOf` and the like, which keep insertion
order; a plain `HashMap` or `HashSet` of cards would bring the problem back.

**Following a card through your own move.** An ability that moves a card expects it where it
put it (the rule's example 2: Throne Room expects the card in play). So a move can hand back a
new `Tracked` for the card's new stay: `gain` does, and `trashAndTrack` does for Noble Brigand
and Thief ("gain the trashed cards"). Handles stay immutable rather than following the card
themselves: one `Tracked` is often shared (every ability responding to a gain gets the same one),
and if Watchtower's trashing moved that shared handle along, Royal Seal would wrongly still find
the card.

**Possible refactor.** Make the other moves (`trash`, `discard`, `putOnDeck`, setting aside)
return `Tracked?`, the card's new stay or null if it couldn't move, instead of `Boolean`. Then
any ability could follow a card through its own move, and `trashAndTrack` would fold into
`trash`. The cost: Kotlin has no truthiness, so each `if (trash(x))` becomes
`if (trash(x) != null)`. Worth it once a second card needs to follow a card through a trash,
discard or put-on-deck move. Until then, an `…AndTrack` variant per verb is enough.

## Trigger windows

`Game.respondTo` (game/Triggers.kt) handles eight occurrences: an Attack being played, a card
having been played (after-play), a card being gained, trashed or discarded, a turn starting, a
Buy phase ending (Treasury) and a turn ending. Next use: when-buy. Each is a new `Occurrence`
case plus an `on…` method on `Trigger`, and the compiler will point at the `when`s that need to
handle it.

**One route per verb.** Gaining, trashing and discarding each have one implementation, in
`PlayerScope` (`gain`, `trash`/`trashAll`, `discard`/`discardAll`): it moves the cards, then
raises the occurrences and opens the window. Everything else that gains, trashes or discards
(`Play.trashSelf`, `trashFromDeck`, `discardFromDeck`, Clean-up, Watchtower) calls those.
`Game`'s own `gain`, `trash` and `discard` only move cards, and are marked `@BypassesTriggers`,
a Kotlin opt-in requirement: calling one without `@OptIn` is a compile error, so card code can't
skip the window by accident. (`internal` can't do that: cards and engine are one module.) Tests
opt in, in build.gradle.kts, to arrange scenarios. `Game.move` refuses the trash as a destination
and the gain, trash and discard reasons. When-buy will be the fourth route, in `Turn.buyPhase`.

**Batches.** Cards one effect trashes or discards together all move first, then one window
opens for all of them (`respondTo(List<Occurrence>)`), with one occurrence per card. So an
ability that each card sets off ("when you trash a card": Priest) resolves once per card, and
the player orders all the abilities together. Gains are never batched: each has its own window.

**Buying.** After paying and before gaining, buying opens a window for
`Occurrence.CardBought`, which carries the cost paid (Talisman asks it) and the pile; then the
card is gained from that pile, if one's left. That gain's `CardGained` says it was `bought`
(Hoard's "if you bought it", `whenGains(onlyIfBought = true)`); a copy gained on when-buy isn't.
When-buy abilities are `whenBuys` (Talisman and Goons in `whileInPlay`, Embargo's tokens in a
`GameRule.GlobalAbilities`), given the purchase: what was bought, from which pile, and its cost then.
`Trigger.onCardBought` stays for "when you buy this", which no card has yet. An ability that
isn't a card's (an Embargo token) makes a `Response` with no `source`, named by its `label` (the
rule's `name`, "Embargo token"). When one is among the choices, the player picks by name
(`choose`) rather than from the cards. Copies of one ability resolve without asking when the
order can't matter (two Goons, two Embargo tokens): see `Ability.orderCantMatter` below.

A card with an ability that responds from hand, or as what the occurrence is about, implements
`Trigger` (game/CardDef.kt); what it does while in play is `whileInPlay` (see "Abilities while in
play, and the game's own" below). `Trigger` has one
method per kind of occurrence (`onAttackPlayed`, `onCardGained`), each returning `null` by
default. A card overrides the ones it cares about and returns the one response it offers right
now, or `null`; it decides whose occurrence and where it has to be. The window asks each player's
hand and play area, plus the occurrence's `subjects` (the gained card, for "when you gain this"),
and every ability in effect (`Game.abilitiesInEffect`, below). `AttackReaction` and `GainReaction` are shortcuts that
write the method for "reveal from your hand" Reactions, and `WhenGainThis` writes it for "when
you gain this" (Mint, Border Village). That one matters for more than length: every player is
asked about the occurrence's `subjects`, so a card that forgot to check who gained it would
have its ability resolved by every player. `WhenTrashThis` and `WhenBuyThis` will follow with
their first cards. Tunnel, the one "when you discard this" card so far, still writes its own:
its "other than during Clean-up" and "you may" don't fit the shape yet, so a `WhenDiscardThis`
waits for a second card to show what it needs.

The call stack is the stack of what's being resolved. If something needs to *ask* what's being
resolved (the console showing "reacting to Bot's Militia", a card checking whether an Attack is
underway), add a `game.resolving` stack that `respondTo` pushes and pops with try/finally.

### Triggers that aren't Reactions

A card that enters play *while an occurrence is still being resolved* can trigger on that same
occurrence (Innovation + Livery; see CORNER_CASES.md, "Triggers").

The window re-checks what each player could do after every response, so this mostly falls out. Done:
cards in play (Royal Seal's `whileInPlay`) and the occurrence's own card (Border Village) as sources,
once-per-occurrence triggers, mandatory triggers, the player choosing the order, and abilities
staying triggered (next paragraph).

**Triggered abilities stay triggered.** Re-checking alone gets the opposite case wrong: a card
that triggered and then left would stop being offered, but an ability that has triggered
resolves even if what let it trigger has changed ("Resolve all triggered abilities"; Mint 5: a
Royal Seal the gained Mint trashed still puts the Mint onto the deck). So `respondTo` keeps, for
each player, the once-per-occurrence responses they've been offered and haven't resolved, keyed
by occurrence and ability. On each pass what a card offers now wins, and what it offered earlier
fills in for one it no longer offers. A kept response is dropped only when it couldn't do
anything (`Response.canResolve`, "to the extent possible"):
- `Response.needs` lists the cards it has to find where they were. `whenGains(movesGainedCard =
  true)` adds the gained card for an ability that moves it (Royal Seal, Sailor), so once
  Watchtower has trashed it, Royal Seal isn't offered. Pirate needs itself in hand.
- An ability from the registry must still be in it. (One worked out afresh, Royal Seal's or a
  rule's, can't end, so it isn't checked.) A once-only ability is removed as it
  resolves, and that can happen in a window nested inside this one: two extra turns trigger as
  a turn ends, the first is taken, and the second triggers again as that one ends and is taken
  there. The outer window, which kept it as triggered, mustn't then take it again.

Reactions revealed from hand aren't kept (`oncePerOccurrence = false`): being in hand is what
lets them respond, so they're offered only while there. The "if" of "when X, if Y" goes inside
the effect, checked as it resolves: Outpost's one-extra-turn limit, and no extra turn once the
game has ended.

Still needed:

- **One registry for abilities that last** (game/Abilities.kt). What a play sets up to work for
  a while or happen later is an `Ability` in `Game.abilities`, the only list of them. An ability
  has two independent parts:
  - **How long**, a `Lifetime`: `ThisTurn` (only in the turn it was set up in, even if Clean-up
    never runs), `UntilNextTurn` (ends as its owner's next turn starts, before anything else),
    `WhileRemains(card)` (Blockade), or `Unlimited` (until it happens, for one that happens once).
  - **What it does**, a `Behavior`: either a `Modifier`, which changes how something works and is
    read where that's worked out (`CostChange` in `Game.costOf`, `CoinValueChange`,
    `BonusChange`, `CleanUpDraw`, `AttackProtection`), or `Triggered`, which the window asks for
    a response to each occurrence (`AtStartOfTurn` for Caravan, `AtEndOfBuyPhase` for Treasury,
    `AfterTurn` for Outpost, `WhenGains`, `AfterPlays`). A triggered ability that happens `once`
    ends as it resolves.

  Card code says the lifetime once, as a block, and the abilities inside it:
  `untilNextTurn { protectFromAttacks() }` (Lighthouse), `thisTurn { reduceCosts(1) }`
  (Bridge), `untilNextTurn { whenGains(right, about = Phrases.DRAW.about(player = right)) { draw(1) } }` (Monkey),
  `whileRemains(gained) { whenGains(…, doneBy = victim) { gain(Curse) } }` (Blockade).
  `atStartOfNextTurn`, `atEndOfBuyPhase` and `takeExtraTurn` set up one triggered ability each.
  So any change can last any lifetime: Bridge Troll's "this turn and your next turn, cards cost
  $1 less" is a `thisTurn { }` now and another inside `atStartOfNextTurn { }`.

  The window asks every player for responses from every ability, since the one resolving isn't
  always the owner (Corsair's victim). A `Response` has an `ability` key for once-per-occurrence,
  so Throne Room + Monkey's two abilities both fire. Copies of one card's abilities resolve
  without asking the order when it can't matter (`Ability.orderCantMatter`): ones that go on
  after resolving, and ones that keep nothing in play (two Treasuries). Two Outposts still ask.
  Triggered abilities are always mandatory: "you may" is a question inside the effect, and
  "once this turn" is the effect ending its own ability (`TriggerScope.endThisAbility`), before
  doing anything else. Sailor does both; "the next time" Durations (Cage, Search) will end
  theirs too.

  **How a response is shown: as what reminds you of it (protocol 41).** At the table, what will happen later is
  kept in front of you as a reminder: a Duration stays in play, a Boon to receive next turn sits beside you. So the
  window shows each response as its card only where the card is such a reminder (`remindsOf`, in `Triggers.kt`): in
  a zone that keeps reminders, which each zone says for itself (`Zone.remindsOfAbilities`: a hand, play, a mat,
  cards set aside), or one of the cards the window is about (a card just gained). An ability whose card has moved
  on, to a discard pile or a deck, is shown as itself, in the words the status's "In effect" list has for it too
  (`Ability.whatItDoes`, in `AbilityWords.kt`), with its card after them: Blessed Village, gained last turn, with
  "Receives {card:The Sea's Gift} ({card:Blessed Village})"; Possession's extra turn, Possession discarded, with
  "{player:1} takes an extra turn ({card:Possession})"; just the card's name for an ability with no words. Since the
  2025 rules stop a Duration's later ability once it leaves play, a Duration's is always shown as the card (the
  1st-edition-only Mandarin, never updated, could still take one out of play; we leave that be). Its source is
  still the card, for the rules and the log; only how it's shown changes.

  **A response window is always one option question (protocol 42).** It used to be a card choice when every
  response was a card, and options otherwise, so the bots, the test script and the client each had to answer the same
  window two ways, and which way depended on where a card happened to be. Now it's always options, one per thing that
  responds, with "None" last where none must happen. Each option's value is its `Offer`, so a bot judges a response by
  its card (`wantsToRespond`, in `pickResponse`) whatever words it's shown in, and a test script picks one by its card
  (`script.response(Moat)`, `script.noResponse()`). Each option shown as a card says so (`Option.shownAs`, and
  `Ask.Option.cards` in the protocol); its key is the card it comes from either way. The client shows those where
  they are, the rest in a column of their own, OTHER, numbered after them, and leaves "None" (key "none") unnumbered,
  for Enter, as a card question does.

  **What's in effect, in the status.** The console's `status` ends with an "In effect" list
  (`cli/AbilityText.kt`, `inEffect`), in rich text, the same for everyone. First the whole game's rules, each
  with the card that brought it (`Game.rulesFrom`): "All game: Curses are also Treasures that
  make $1 (Charlatan)", and for a `GameRule.GlobalAbilities`, its required `about` ("All game: Anyone
  who gains a card in an Action phase draws a card (Footpad)"). Setups and piles get no line.
  Then the current turn's extensions that have a `show` ("This turn: Cards named for War Chest:
  Duchy"), so a card's turn data shows once its key says how. Then every ability not yet ended,
  one line each: "This turn: Cards cost $1 less (Bridge)", "Until Alice's next turn: Attacks don't affect Alice (Alice's Lighthouse)". Most of
  the line is generated. When it works comes from the lifetime, or from the kind of trigger for
  one that happens at a moment ("At the start of your next turn"). The card and whose it is come
  from the ability. What it does comes from the behavior where that's data: a cost reduction
  takes a `CardSpec` rather than a lambda (`reduceCosts(2, ActionCard)`), so it can say "Action
  cards cost $2 less". Where the behavior is a lambda (the `when…` triggers, `afterPlays`,
  `changeCoinValues`, `changeBonuses`, `atEndOfTurn`), the card code gives a few words as an
  `about` from its `Phrases` ("+1 VP per Action card gained"; see "The last English out of card code"), optional
  for the abilities never listed. The at-a-moment ones (`atStartOfNextTurn`,
  `atEndOfBuyPhase`, `atStartOfCleanUp`) need none: "At the start of Alice's next turn: Alice's Caravan"
  says enough. Both `when`s in the wording have no `else`, so a new kind of ability or lifetime
  won't compile until it's worded. The `about` texts are fixed when the ability is set up, so
  they name players rather than saying "you" ("{player} trashes the first Silver or Gold…", the victim), and
  read the same to everyone. A "once" ability (Herbalist, Sailor) says "once" in its `about`,
  since it ends itself inside its lambda. The log's line for an ability resolving
  (`OngoingAbilityResolved`) could show its `about` too.

  Abilities that aren't set up by a play: the first is Farmhands' (`PlayerScope.playAtStartOfNextTurn`,
  from a when-gain ability). Its source is the set-aside card it will play, not the Farmhands, so
  that's what the player sees when ordering it, and two set-aside copies of one card need no
  choice. Next behavior: when-trash (Priest: the occurrence exists, so it needs a `whenTrashes`
  in `OngoingScope`).

  **Abilities while in play, and the game's own.** What a card does while it's in play is said in
  `CardDef.whileInPlay`, with the words a play uses (`whenGains`, `whenBuys`, and any modifier):
  Royal Seal, Talisman, Goons. Those three are the only ones: the 2022 errata changed every other
  "while this is in play" card (Highway, Quarry, Hoard, Haggler, Lighthouse and the rest) to set
  its abilities up when played, and these three weren't in the new editions to be changed. (Older
  versions of changed cards aren't wanted: see "Card versions" below.) What a card gives every player for the whole game is a
  `GameRule.GlobalAbilities` whose `setUp` says the same way, with `player` as each player: Footpad's
  draw, Embargo's tokens, Trade Route's tokens. Both are `Ability`s, so they work exactly like
  the registry's, but nothing sets them up or keeps them: `Game.abilitiesInEffect` works them out
  from the cards in play and the rules every time it's asked, and both the trigger window and
  `Game.modifiers` read only that. So they come and go with the card, or the tokens, with no
  bookkeeping, and first-edition Highway ("while this is in play, cards cost $1 less") is just
  `whileInPlay { reduceCosts(1) }`. A card's abilities have `Lifetime.WhileRemains` (its place in
  play) and its card as `source`; a rule's have `Lifetime.Unlimited`, no `source` (so the log
  names none: `recordResolved`), and the rule's `name` for choosing.

  Being worked out afresh, they aren't the same objects from one ask to the next, but the window
  must count each once per occurrence. So each carries a `SameAbility` key: where it comes from
  (the card, or the rule), whose it is, what it was said for (`concerning(pile) { … }`), and its
  place among the abilities said for that. Embargo and Trade Route say each pile's abilities
  `concerning(pile)`, so a token added to one pile changes nothing for another's: keyed by place
  among all of them, as at first, one more token on an earlier pile made a later pile's token
  look new, and trigger again in a window already open (now a test). Within one subject, the
  source must still say the same abilities in the same order each time: Trade Route's rule says
  one per pile that setup put a token on, each checking in its condition whether the token is
  still there. The place is counted among those of one kind (the `Behavior`'s class), so an
  ability that comes and goes (Canal's `if (isYourTurn()) reduceCosts(1)`) shifts only those of
  its own kind said after it: a cost change can't make a when-gain ability look new (a test).
  A trigger said only sometimes goes after the others of its kind, or in a `concerning` of its
  own. The other ways considered: equality by the ability's properties fails on its lambdas
  (each look makes new ones, and two that differ only in theirs would be equal), and a key
  named in card code, though stable, makes every ability name itself.

  Since nothing keeps them, none can happen just once or end itself
  (`endThisAbility`): "once" works by removing a kept ability, so for these it would quietly
  happen every time. Both fail loudly instead. And `whileInPlay` and a
  rule's `setUp` should only say which abilities there are, leaving every check to the
  abilities' conditions: they run on every modifier lookup (every cost), and anything they
  check there would be stale by the time the ability is asked. They read data without adding
  any (`extensions.get<T>()`, not `getOrPut`), since looking mustn't change the game. Projects, Landmarks and States can be rules or abilities the same way.

  **What working them out costs.** Every look builds the list anew, running each card in play's
  `whileInPlay` and each rule's `setUp` for each player. At first the trigger window looked once
  per player at every step, though a player passing changes nothing: about 10,000 of the 14,500
  looks in a 3-player bot game, which made bot games about 60% slower than before (12 to 20 ms).
  Now it looks once for everyone (`lookForOffers`), and again only after a response resolves:
  about 1,100 looks, and bot games are back to 12 ms. Most looks left are cost lookups (about
  2,400 a game, then `canBuy`). If those ever matter: a batch `costsOf(cards)` that gathers the
  cost changes once for a whole buy decision, rather than a cache, which would have to know
  when card code changes extension data directly.
- **Any player can play a card on any turn** (Pirate). `Turn.play(card, by = …)` puts it in that
  player's play area, and the `Play`'s player is theirs, not the turn's. `PlayerScope.playNow`
  is the card-side way in. The turn keeps who played what (`Turn.playedBy`, `Play.playedThisTurn`),
  and `Turn.giveBonus` ignores +Actions, +Buys and +$ from another player's card. Still open:
  the counters a `Play` shows (`actions`, `coins`) are the turn's, not its player's.
- **The game decides a card's types** (`Game.typesOf`, `Game.isType`), and what a Treasure
  makes (`Game.baseCoinValueOf`, then this turn's changes in `coinValueOf`): the printed ones,
  plus what the kingdom adds. A card says what it adds for the whole game in
  `CardDef.inGamesUsingThis`, a list of `GameRule`s (Charlatan: `AlsoTreasure(Curse, coins = 1)`),
  which the game collects at setup. Card code asks through `CardQueries` (`gained.isAction`,
  `card.isDuration`), member extensions that `PlayerScope` and `OngoingScope` implement, which
  ask the game; engine, bot and console code ask the game directly. `def.isType` and `def.types`
  are the printed types only, and `def is Treasure` is for using a Treasure's own members
  (`coinValue`). A card that's a Treasure only by a rule has no `effect()`: playing it makes its
  $ (`Turn.instructionsFor`). Today every copy of a card has the same types; when an effect
  changes some copies only, while it lasts (Inheritance: your Estates), the `Card`
  versions of `typesOf` and `isType` are where that goes. One place still reads the
  definition: the bots' `actionRole`, since no rule makes anything an Action yet.
- **`@CardCode` (a `@DslMarker`) marks the card scopes**: inside nested blocks (an `attack { }`,
  an `untilNextTurn { }`), unqualified names reach only the innermost scope. Using an outer one
  takes a label, `this@effect`, so `player` can't silently mean the attacker instead of the
  victim. No existing card had to change when it was added.
- **Staying in play** is decided by the abilities with a turn still to come: each keeps some
  cards in play (`Ability.keepsInPlay`). A Duration's abilities that outlast the turn keep it
  there, and are tied to it (2025 rule): if its play loses track of it, they work for the rest
  of the turn and then end. `Play.playAsThroneRoom` adds the throne-room to what its Duration's
  abilities keep, and ties its replays' abilities to itself. Cards that stay for the rest of the
  game (Champion, Hireling) will have `Unlimited` abilities that keep them.
- **Turns are kept** (`Game.lastTurnOf`), and each records who gained what in which phase
  (`Turn.gainedBy`, `Play.gainedThisTurn`), for Smugglers and Treasury. What the game keeps
  is a `TurnRecord`: plain data (player, number, counters, phase, plays, gains), with no
  reference to the game. A `Turn` is that record plus the game, made when it's needed
  (`Game.currentTurn`), as a `PlayerScope` is: it plays the phases, and holds a `PlayerScope`
  for their choices, draws and gains rather than being one. (It used to extend `PlayerScope`,
  which let anything holding a turn, even an old one, act for its player.) Card code reaches
  the turn through `Play.turn`, for its counters and records. An ability remembers the turn it
  was set up in by its number. Tests that need a player to gain outside any play use
  `CardTest`'s `bob.gains(Silver)`.
- **Nothing points back at the game**, including the code inside abilities: a lambda keeps
  whatever it uses from outside it, so ability code takes what it needs from its receiver or
  parameters, not from the scope it was written in (see `Ability`). `assertNothingPointsBack`
  (test code) follows every reference the game holds, by reflection, and fails if one leads
  back; it runs after every `CardTest` and at each purchase in bot games with every card.
- **Facts about the occurrence are fixed when it happens.** Livery checks the gained card's cost
  at the time of the gain, even if the cost changes before Livery resolves. But "when X, if Y"
  checks Y when resolving.
- **After-play is an occurrence** (`Occurrence.CardPlayed`), and Merchant is a this-turn
  ability on it, so `Turn.afterEachPlay` is gone. Since the window asks again after every
  response, a Merchant played while a Silver's after-play abilities are resolving would still
  see that Silver, as the rules say. Nothing can do that yet, so it's untested.

## Data cards keep: extensions

Data a card needs that the engine has no reason to track goes in an `Extensions` bag
(game/Extensions.kt), so the card's data is defined next to the card and the engine grows no
card-specific fields. Each kind of data is a class of its own implementing `Extension`, nested
in its card (`WarChest.BlockedCards`, `Embargo.Tokens`, `PirateShip.Mat`, `TradeRoute.Token`,
`TradeRoute.Mat`, `Island.Mat`), and the class is its key, as in Guava's class-to-instance map: a bag holds at
most one of each. `turn.extensions.getOrPut(::BlockedCards)` (`WarChest::BlockedCards` outside
the card) returns that turn's, made with the constructor the first time; `reified` makes the class known at runtime, so the lookup's cast is
a checked one, and card code never casts. `extensions.get<Embargo.Tokens>()` reads without
making one (null if there's none), for code that only looks, such as working out abilities. There are four bags: the turn's (`Turn.extensions`,
which ends with the turn: War Chest's names), each player's (Pirate Ship's tokens, Island's mat), each Supply
pile's (Embargo's tokens), and the game's (Trade Route's mat). Values are plain data, never a
scope, which `assertNothingPointsBack` checks. (Earlier, an `Extension<T>` key object held a
value of any type, such as a `MutableList<CardDef>`. A class says what the data is, can say
what it does with it, `blocked += card`, and describes itself.)

A class may say how players see it (`shown()`, returning null to show nothing): the console
prints a player's bag in `status` and a pile's in the Supply listing (`Extensions.shown`), so it
needs no code for each card. Data players don't see doesn't override it.

The rule for what goes where: a mechanic several cards share, which the rules talk about in
general, is an engine field (VP tokens; later Coffers, Villagers, Debt, the Tavern mat); data one
card owns goes in a bag, printed or not. That goes for a mat of cards too: Island's and Native
Village's mats are zones kept in the player's bag (`Island.Mat`, `NativeVillage.Mat`), made the
first time the card is played. The game needn't know a zone to track a card on it: it keeps where
each card is, and `Game.cardsOf` finds a player's cards by their zones' owner, so they're still
scored, shown in the remote view and listed in the console's status (found from the cards, by
zone class, not by field). The Tavern mat stays a field, since Reserve is a rule for every
Reserve card; Exile will be one too. `Extension.shown` isn't used for these mats, since it knows
nothing of who's looking, and the Native Village mat is face down. Embargo's tokens
act through `GameRule.GlobalAbilities`, abilities that aren't any card's (see "Abilities while in
play, and the game's own"). Trade Route uses all of it: its tokens are pile extensions, its
shared mat is in the game's bag (the console lists the game's bag under the Supply), the token
moving is a gain ability in its `GameRule.GlobalAbilities` (`whenGains(from = pile)`, one per
pile that started with a token),
and putting the tokens out is a `GameRule.Setup`, run once before the first hands are dealt.
Later sets' tokens on piles, and Bane and Obelisk piles (also setup), are the next users.

## Where card code's helpers live

`PlayerScope` holds what card code does with cards: moving them, choosing them, the bonuses
and the common effects. Those share private helpers, so they stay its members, in one file
(Kotlin can't spread one class over several). What card code does with one expansion's
mechanism that isn't cards, though, is written as extension functions on `PlayerScope` in that
mechanism's file: `moveToken` and `moveEstateToken` in Tokens.kt, `receiveBoon` and
`othersReceiveNextHex` in Boons.kt, `takeState` and `flipState` in States.kt. Card code calls
them as it calls members (`receiveBoon()`, inside a `Play` as anywhere), each mechanism is in
one file, and `PlayerScope` doesn't grow with each set. They use only what `PlayerScope`
shows; a mechanism's private lookup (`boonPlaces`) moves with it. The cost is an import in
each card file that uses one. `attack`, in Play.kt, was already written this way. Later sets'
mechanisms that aren't cards (Artifacts, Projects, Ways, Traits) go the same way.

## Prosperity

Started in cards/Prosperity.kt with the cards that needed the engine to change first: Mint (its
when-gain ability happens even after the Mint has been moved), Watchtower, and Royal Seal (1st
edition) for the trigger window; Charlatan for types that depend on the game (see "The game
decides a card's types" above). Then the Treasures that do things when played: Crystal Ball
(plays an Action in the Buy phase), Tiara (plays a Treasure twice, as a throne-room), Quarry
(a cost reduction that asks the card's types: `reduceCosts(2, ActionCard)`, a `CardSpec`, which
asks the game for types and says which cards it's for in the status), Bank, and the 1st edition's Venture and Loan. Then cards with their own cost or buy
rule: Peddler overrides `CardDef.ownCost`, where `Game.costOf` starts before applying changes,
and Grand Market overrides `CardDef.mayBuyThis`, which `Game.canBuy` asks and `Turn.buyPhase`
uses to filter what's offered (so bots never see what they can't buy). The bots play every
Treasure before buying, Coppers included, so they rarely get to buy Grand Market: choosing the
buy before playing Treasures (see "playing around Corsair") would fix that. Then the cards that
fitted as they were: Anvil, Worker's Village, Clerk (`Trigger.onTurnStarting` and `playNow`),
City, Magnate, Rabble, Vault, Expand, Forge and King's Court. The bots don't use them well yet:
they never buy the $7 cards (Gold comes first), and they never discard a Treasure to Anvil.
Then VP tokens (`Player.vpTokens`, `PlayerScope.plusVp`, counted in `Game.score`) and the
cards that give them: Monument, Bishop, Investment and Collection, with the 1st edition's
Counting House and Mountebank, which needed nothing new. The bots buy the Actions among them by
the usual rules, but never Investment or Collection (Treasures they have no rule for); Investment
is cashed in for VP at 3 or more, or near the end.
Then naming a card, for War Chest and the 1st edition's Contraband. It's its own question,
`Decider.nameCard`, since any card may be named, even one not in the game: a `NameChoice` has
suggestions (the cards that could matter), the player the name affects, and a `NameFor` reason
(`GUESS`, `BLOCK_GAIN`, `BLOCK_BUY`) so a bot can name well. The console takes a typed name.
`PlayerScope.nameACard` logs the name; War Chest keeps the names said for War Chests this turn
in the turn's extensions (below).
Contraband's ban is a this-turn `BuyBan` modifier (`OngoingScope.forbidBuying`) that
`Game.canBuy` reads alongside `mayBuyThis`. Wishing Well now names through the same question,
and the bot guesses the card it has most of in its deck rather than always Gold. The bots buy
Contraband and War Chest a little above Silver.
Then buying as an occurrence (see "Buying" under Trigger windows), for Hoard (2022) and the 1st
edition's Talisman and Goons, with Embargo's tokens moved onto it. The bots buy Talisman a little
above Silver; they never buy Goons or Hoard, since at $6 Gold comes first.
Then the 1st edition's Trade Route, with a card's "Setup:" as a `GameRule.Setup`.

Then Platinum and Colony, and with them Prosperity joined random kingdoms
(`CURRENT_KINGDOM_CARDS`). `Game` takes `usesColonies` and adds the two piles to the Supply
(Platinum after Gold, Colony after Province); `isOver` checks the Colony pile too. The console
decides by the rules' suggestion, one kingdom card picked at random (`decideColonies`), and
touches the random numbers only when there's a Prosperity card to decide about, so other
kingdoms play as they did for a seed. `--colonies` and `--no-colonies` set it by hand. Bots put
Colony first and Platinum above Gold; while more than a few Colonies are left an early Province
waits behind Gold, and Duchy and Estate wait until the Colonies (or Provinces, without them) run
low (`nearEnd`).

Then the bots learned the Prosperity cards they had been leaving alone (the notes above say what
they did before):
- The first copy of a strong Action (printed $6 or more: Grand Market, Goons, King's Court,
  Forge, Expand) beats Gold, and Bank at $7, if the deck has room for it; the first Hoard beats
  Gold too. Investment, Collection and Anvil rank a little above Silver. Big Money's whitelist
  has since been reworked by hand (Charlatan, Monument, Magnate, Tiara, Clerk and Rabble in;
  Mountebank and Goons out). Its tiers are 100 apart, so the whitelist has a band of its own
  (2001 to 2999) however long it grows, and `onlyOne` lists the cards it buys a single copy of
  (Chapel, Mine, Courtier, Clerk, Remake, Soothsayer). The whitelist lists Kingdom piles, not
  cards, so a split pile can be on it: any card from a listed pile counts, ranked by its pile
  (Knights, so the bot buys whichever Knight is on top).
- Copies beyond that one, which come some other way (another player's Jester), are trashed as
  junk is. `BuyRules.mostWanted` says how many copies of a card the rules want, if there's a
  limit (Big Money: 1 of each `onlyOne` card; the balanced rules have none), and the bot's
  trashing counts those beyond it as spare, both when choosing cards (Chapel) and when asked
  yes or no (Watchtower). It counts copies down as it picks, so the copies it wants stay: a
  hand of two Chapels and none elsewhere trashes one. Before this, Big Money ended a game
  holding three Chapels Jester had given it.
- Anvil's discard carries a `GainLimit` like a remodeler's trash, with a `fixedLimit` of $4 since
  its limit doesn't depend on the card discarded. The bot discards a Treasure making at most $1
  (a Copper) when the gain is worth having.
- Coppers stay in hand when the rest of the Treasures can buy a Grand Market the bot wants more
  than anything the Coppers would buy. That's the narrow version of choosing the buy before
  playing Treasures (see "playing around Corsair").
- Cards that must trash from the hand (Bishop, Trade Route, Investment) are played only with junk
  in hand, or for Investment to cash in. Playing them every time ate the bots' money: with
  Bishop and Investment both, decks shrank to three cards that never bought a Province, and the
  game ran to the turn limit on VP tokens.
- A bug found along the way: with one Treasure left in hand the bot took the choice for Tiara's
  "choose one" and played it whatever its rules said.

## Alchemy

All twelve cards, in cards/Alchemy.kt, with the 2022 Herbalist and Alchemist and the 2023
Possession, and Potion in Basic.kt.

**Potion costs.** A card says `potion = true` (`CardDef`'s last parameter, after the vararg of
types, so it's given by name). `Game.costOf` stays the $ part, which cost changes work on, and
`Game.potionsIn` gives the Potion part, which nothing changes. A `Cost` qualifier has both parts
and `CostRelation.allows` compares them part by part, so every "costing up to $5" in the cards
already excluded Potion cards without being touched. `GainLimit.specFor` keeps the given-up
card's Potion in the limit, unless the limit is fixed. `costText` writes "$4P" for prompts, the
Supply and the log. The turn keeps `potions` beside `coins`; a played Potion adds one
(`Play.producePotion`) and buying spends them.

**Cards that said "$" before Alchemy.** Swindler (same cost, Potion included), Saboteur (its gain
keeps the Potion) and Talisman ("$4 or less" has no Potion) changed; War Chest's suggestions
now use its own spec. The rest were right already, since their limits have no Potion.

**Possession, as abilities for a turn still to come.** Possession does four things: an extra
turn, someone else controlling it, that player gaining what the possessed one would, and the
possessed player's trashed cards set aside until the end of the turn. The card says all four:
- `takeExtraTurn` returns an `ExtraTurn`, a handle to the turn (it's the ability that will give
  it, and the turn remembers it as `TurnRecord.startedBy`). `during(extraTurn) { … }` sets up
  abilities with `Lifetime.DuringTurn`: they work only while that turn is played, and end with
  it, or once it won't happen (the ability that would give it is gone);
- `controlPlayer(possessed)` is a modifier, `PlayerControl`. Only two places read it, through
  `Game.controllerOf`: `deciderFor`, which sends the possessed player's decisions to the
  controller (nothing is swapped, so there's nothing to restore), and the one-off at the start
  of `gain`, `controllerGains`. Nothing else knows a controller exists;
- `whenTrashed` sets their cards aside, an ordinary when-trash ability (so it's ordered with
  Fortress, as the rules say), and `atEndOfTurn` (`Occurrence.TurnEnding`, after Clean-up's
  draw) puts them into their discard pile.
"Not a 2nd extra turn in a row" is the extra turn's `condition`, like Outpost's limit. The two
abilities share the set-aside zone by capturing it, a plain value like a player.

The gain rule is *when-would-gain*: the card is never gained, rather than gained and then given
away, which is why it's a check in `gain` and not a when-gain ability. The only other card like
that is the 1st-edition Trader (Hinterlands). If it comes, a when-would-gain window for everyone
may be worth it, and Possession could move onto it.

**New abilities and helpers**, general rather than per card: `atStartOfCleanUp` (Alchemist, with
`Occurrence.CleanUpStarting`), `whenDiscards` in `OngoingScope` (Herbalist), `playInAnyOrder`
(Golem), and `discardOrPutBackTopCard`, moved out of Spy for Scrying Pool. `ScoringScope` is now
a `CardQueries`, so scoring code can ask `it.isAction` (Vineyard).

**Bots.** A Potion in a cost counts as $2 when valuing an Action (`POTION_WORTH`), so Familiar
ranks like a $5 and Golem like a $6 (a "strong" Action whose first copy beats Gold). Both bots
buy one Potion when the Supply has a Potion card they'd want (`wantsFirstPotion`): Balanced at
16, above any $4 or $5 Action; Big Money just above its whitelist, which has no Potion cards
yet, so it never does until one is added. Apprentice and Transmute must trash, so they're played
only with junk in hand. Herbalist asks with `Purpose.TOP_DECK`, so the bot keeps a Treasure worth
drawing. Balanced avoids Possession: see "A bot possessing someone" in CORNER_CASES.md.
Ideas: value Familiar above Golem (it's the stronger card); a second Potion in an Alchemy-heavy
kingdom; Vineyard and Philosopher's Stone, which no bot buys.

## Cornucopia & Guilds

The 2024 second edition, which combined the two sets, in cards/CornucopiaGuilds.kt; the cards it
removed are in a "1st edition only" section, as for the other sets. It was done in rounds,
by what each part needed from the engine:

1. **Cards that needed little (done):** Hamlet, Menagerie, Shop, Advisor, Farmhands, Remake,
   Carnival, Horn of Plenty, Hunting Party, Jester, Journeyman, Soothsayer and Fairgrounds. New:
   - `oneOfEachName` and `differentlyNamedCount` (game/Card.kt) for "differently named
     cards" (Investment uses them too); "a copy of a card in play" is `card !in inPlay`.
   - `ActionCard or TreasureCard`, a `CardSpec` of either type, "an Action or Treasure".
   - `playAtStartOfNextTurn` (Farmhands; see "Trigger windows" above), with a fix it showed up:
     an "at the start of your next turn" ability set up while a turn is starting waited for that
     same start (`Ability.isOwnersNextTurnStarting`). Nothing could play a Duration at the start
     of a turn before.
   - `NameFor.SKIP` (Journeyman): the bot names the junk it has most of still in its deck.
   - The log shows a card set aside face up to everyone.
   Bots: Horn of Plenty is played last among Treasures, like Bank; Jester's copy goes to the bot
   if it would buy one, else to the other player; picking another player's card to discard
   (Advisor) takes the most expensive. Neither bot buys Fairgrounds (no kingdom Victory card
   that isn't an Action is bought), and none of these cards has a buy rule of its own yet.
   Herald waits for overpaying (round 3), so that it's whole when it comes.
2. **Coffers (done):** Candlestick Maker, Plaza, Baker, Butcher, Footpad, Merchant Guild. New:
   - `Player.coffers`, like VP tokens a field rather than an extension, since the rules
     treat Coffers in general; `plusCoffers`, and `GameEvent.CoffersTaken`/`CoffersSpent`.
   - **Spending at any question.** The 2022 rule lets a player spend Coffers at any time in
     their own turn, even in the middle of resolving an ability. So every `Decider` method
     returns an `Answer`: `Chosen(value)`, or `SpendCoffers(count)`, which the engine applies
     (checking it's their turn and they have that many: `Game.coffersSpendableBy`) before asking
     the same question again, made afresh: `PlayerScope.ask` and the loop in `chooseCards`
     rebuild the options and the prompt, so the Buy phase's "(you have $6)" and its affordable
     cards follow the spend. The console takes `coffers N` at every question (`coffers` alone
     spends one; spending all, as it once did, was too easy to do by mistake); the bot spends only before buying, exactly what it takes to afford a card it
     wants more than any it can already buy. The same answer will serve Villagers (Action
     phase) and paying off Debt, which the rules also allow at any time in your turn.
   - A question with nothing to choose isn't asked, so it offers no chance to spend. That
     matters only if no card at all is affordable when buying (every $0 pile empty).
   - `spendAnyCoffers` (Butcher): a card's own "spend any number" question, from 0 to all, with
     options made again if the player spends some the usual way meanwhile. Each option's value is
     the `GainLimit` that spending that many allows (see "Prompts worded from the choice"). Butcher's spent
     Coffers still give +$1 each, as spending always does ("Each spent token gives you +$").
   - `GameRule.Setup` gives Baker's starting Coffers; `GameRule.GlobalAbilities` gives Footpad's draw on a
     gain in an Action phase (the start of the turn is in it: see "No start phase" under Empires).
   Bots: a Butcher spends just enough to gain the best card it wants. Plaza's discard is a plain
   discard to the bot, so it discards only Victory cards and Curses, which a Treasure never is:
   it keeps its Coppers (that waits for the guide to each card above). Once the game will end after this turn (`Game.isOver` during the Buy phase),
   the bot spends every Coffers before buying, since any left are worth nothing.
   Still to do: weighing spending now against saving for a big turn (it spends for any card it
   ranks higher); Coffers for overpaying; valuing Coffers cards when buying.
3. **Overpaying (done):** Stonemason, Herald, Farrier, Infirmary; the 1st edition's Doctor and
   Masterpiece. New:
   - The `Overpay` card interface: a card has `whenOverpaid`, run from its when-gain ability,
     which it has only when bought with something overpaid. `overpayMovesThis` says the ability
     moves the card (Infirmary plays it), so it can lose track of it.
   - What's overpaid is a `Cost` ($ and Potions; `Cost.ZERO` for nothing, and Stonemason gains
     Actions costing exactly it). The Buy phase asks for it (`chooseOverpayment`) before
     paying, and `GameEvent.Bought` and `Occurrence.CardGained` carry it. The question is skipped
     under Possession, and when there's nothing to spare and no Coffers to spend.
   - `atEndOfThisTurn` (Farrier), and `playNow` with `times` (Infirmary).
   - `NameFor.TRASH` (Doctor). The bot names the junk it has most of in its deck.
   Bots: they overpay all they have left on their last Buy and nothing before it, except for
   Stonemason, where they choose the amount whose Action they want most. Herald's overpay puts
   the dearest cards on top. Doctor's overpay trashes junk, discards Victory cards and puts
   back the rest. None of these cards has a buy rule of its own yet.
4. **Piles of their own (done):** Joust and its six Rewards (Coronet, Courser, Demesne, Housecarl,
   Huge Turnip, Renown), Young Witch and its Bane, Ferryman and its pile; the 1st edition's
   Tournament and its five Prizes. New:
   - `GameRule.PileOutsideSupply`: a pile of non-Kingdom cards a card brings into the game
     (Rewards, Prizes), made at setup as a `NonSupplyPile`. Cards find it with `game.pile(rule)`
     and gain from it by choosing a card in it (`gain(card)`, as from the trash) or its top
     (`gainFrom`). `Game.gain(def)`, "gain a Silver", still looks only in the Supply: the 2019
     rule that naming a card can gain it from outside the Supply matters to no card we have.
   - `GameRule.ExtraKingdomPile`: "choose an unused Kingdom card pile costing ...", in the Supply
     (the Bane) or outside it (Ferryman's pile). Setup chooses the cards
     (`dominion.cli.chooseExtraPiles`, at random from the kingdom pool, following chains such as
     Ferryman's pile being Young Witch) and hands them to `Game` (`extraPiles`), as it does with
     Colonies; tests name them. The game insists on one for each, and checks them. The chosen
     cards' own rules apply too.
     Which cards can be chosen is a filter on the printed card, not just costs, since others
     choose by type: Approaching Army adds an Attack pile to the Supply. Way of the Mouse and
     Riverboat choose the same way but set aside a single copy instead of a pile; when they
     come, that's a third place the chosen card can go (and maybe a better name for the rule).
   - `CardType.REWARD` and `PRIZE`; `NON_KINGDOM_CARDS` (for naming cards, and summaries).
   - The console's `supply` lists the piles outside the Supply and marks each extra pile with its
     rule's name, "Bane" or "Ferryman's pile" (`Game.extraPileRulesOf`), knowing no card; `cards` shows
     their cards; the setup line names the extra piles. `cards` lists what the piles started
     with (now `Game.cardsInGame`, fixed at setup), not what's left: once it read the top of each pile, and
     dropped the Rewards when they were all gained, and any Supply pile that ran out.
   Bots: they reveal a Province or a Bane whenever they can, set aside a Province for Joust, and
   take Rewards and Prizes by a fixed ranking (Followers, Trusty Steed and Courser first;
   Demesne and Tournament's Duchy near the end). They don't
   buy Joust much (it competes with the other $5s), so its games are mostly tested by hand.
5. **The rest of the 1st edition (done):** Farming Village, Fortune Teller, Harvest, Horse Traders,
   Taxman. Four needed nothing new (`digFor`, `differentlyNamedCount`, Mine's `GainLimit`). New:
   - `PlayerScope.atStartOfNextTurn(card, effect)`: "at the start of your next turn" for an
     ability no play set up, as a play of the set-aside card (Horse Traders, set aside as a
     Reaction on someone else's turn). Its +1 Card is +Cards, and "this" is the set-aside card.
   - Horse Traders' Reaction is a plain `Trigger` (`onAttackPlayed`), not an `AttackReaction`:
     it's set aside, not revealed, and doesn't protect. So `CardType.REACTION` is given outright.
   Bots: they set Horse Traders aside for every Attack. None of these cards has a buy rule of its
   own yet.

## Hinterlands

The 2022 second edition, in cards/Hinterlands.kt, with the 1st edition's removed cards in a "1st
edition only" section. Border
Village and Tunnel came first, as previews (they proved out "when you gain this" from outside the
hand and "when you discard this"). The rest is done in rounds, by what each needs from the engine:

1. **Cards that need little (done):** Crossroads, Fool's Gold, Develop, Oasis, Scheme, Jack of
   All Trades, Spice Merchant, Cartographer, Cauldron, Haggler, Highway, Inn, Margrave, Souk,
   Stables, Wheelwright, Witch's Hut, Farmland; Border Village and Tunnel moved over from the
   previews, with their tests. New:
   - `notOfType(type)`, a `CardSpec` head worded as the rules word it: "a non-Victory card"
     (Haggler), "a non-Treasure card" (Jack of All Trades).
   - `Play.minusCoins` (Souk): takes $ from the turn's pool, not below $0. It isn't a bonus, so
     no `BonusChange` touches it; the log shows it as a negative `BonusGiven`, "-$3".
   - `PlayerScope.shuffleIntoDeck` (Inn): the cards go into the deck, then it's shuffled, even
     with none; `canGainFor`, whether a gain for a given-up card has anything to take (Develop
     asks the order only when both of its gains do).
   - `PlayerScope.lessThan(card)`: "cheaper than this card", Potion included, so card code
     doesn't have to think about Potions (Haggler, Border Village; Band of Misfits now too).
   - Fool's Gold's Reaction is a plain `onCardGained` (another player's gain, from the hand).
   - Cauldron sets up its ability inside `attack { }`, one per victim, as Corsair does: who an
     Attack affects is settled as it's played, and only `attack` knows. Cauldron's player
     resolves each one, not the victim, so the Curse comes before the victim's own abilities
     for that gain (Monkey); `scopeOf(victim)` is how the resolving player makes the victim gain.
   Bots: Crossroads and Inn count as villages; Oasis, Scheme, Cartographer, Highway and
   Wheelwright as cantrips. Develop is played only with junk to trash, like the other cards that
   must trash. A yes/no "discard this?" (Jack's top card) discards what isn't worth drawing. Inn's
   reveal takes every Action. Fool's Gold is always trashed for its Gold. None of these cards has
   a buy rule of its own, and Hinterlands isn't in random kingdoms until the set is done.
2. **"You may play it" (done):** Weaver and Trail (when discarded other than in Clean-up; Trail
   also when gained or trashed), Berserker (when gained, with an Action in play) and Guard Dog
   (from hand when another player plays an Attack). Playing a card at an odd moment was already
   there: `playNow` (Pirate, Clerk) puts it into its owner's play area using no Action, on
   anyone's turn, and Clean-up discards every player's play area. New:
   - `WhenDiscardThis` and `WhenTrashThis`, conveniences like `WhenGainThis`: only for the player
     who discarded (trashed) this card, and not offered in anyone's Clean-up
     (`PlayerScope.isCleanUp`). Tunnel moved onto `WhenDiscardThis`.
   - All three have `optional`: a "you may" ability is a response the player may decline, so it
     reads like any other ("You discarded Weaver. Use an ability?"). A when-gain "may" that's a
     choice inside (Farmhands, Inn, Souk: choose nothing) stays mandatory, or it would ask twice.
     (Trail started on all three conveniences; Round 3 moved it to a plain `Trigger`.)
   Bots: Trail is a cantrip; they always play Guard Dog against an Attack, and Weaver and Trail
   whenever they can (a card responding to its own occurrence).
3. **Exchanging (done):** Trader (2020) and Nomads, and Hinterlands joins random kingdoms
   (`CURRENT_KINGDOM_CARDS`). New:
   - `Game.exchange` / `PlayerScope.exchange` (Rules § IV, "Exchanging"): the card goes back to
     the pile it belongs to (`Game.homePileOf`, in the Supply or outside it: a Reward, Ferryman's
     pile), and the other card comes from its pile to the discard pile, with the new
     `MoveReason.EXCHANGE` ("takes a Silver in exchange"). Neither is gaining, so nothing
     triggers. Only if both can happen (`canExchange`).
   - The bonuses (`plusCards`, `plusActions`, `plusBuys`, `plusCoins`) moved from `Play` to
     `PlayerScope`, since abilities outside a play give them too (Nomads). They go to whoever's
     turn it is, through `Turn.giveBonus`, which now takes any `PlayerScope`; on another player's
     turn only +Cards does anything, as before.
   - Clean-up: `WhenDiscardThis` is never offered in anyone's Clean-up, a rule for every "when you
     discard this" card ("from play" abilities, which work in Clean-up, are another kind).
     `WhenGainThis` and `WhenTrashThis` always are, as for Nomads: Trail is the only card whose
     gain and trash abilities leave out Clean-up, so it implements `Trigger` itself, answering
     its three occurrences the same way, rather than the conveniences carrying a flag for it.
     `WhenTrashThis` isn't `optional` by default, as most when-trash abilities must happen.
   - A class taking two of these interfaces overrides `movesThis` and `optional`, even where the
     defaults agree (Nomads): Kotlin only sees that each is declared twice. Since Empires (Rocks,
     Crumbling Castle), `WhenGainOrTrashThis` does that once, for a card with one ability for
     both.
   Bots: they exchange only junk with Trader, and play Trader only with junk to trash.
4. **The 1st edition's removed cards (done):** Cache, Embassy, Ill-Gotten Gains, Mandarin, Silk
   Road, Oracle, Duchess, Nomad Camp, Noble Brigand, in `HINTERLANDS_FIRST_EDITION`. New:
   - `CardDef.gainedInsteadOfDiscardPile`, as planned above for Nocturne: Nomad Camp is the
     first. `Game.gain` checks it when a gain would go to the discard pile.
   - `PlayerScope.othersFromCurrentPlayer`: the other players in turn order starting with the
     current player (Embassy and Ill-Gotten Gains erratum). `others` still starts at the player's
     left, which is the same on their own turn. The rules' "in turn order" probably means from
     the current player everywhere, so `others` might follow if an off-turn Attack ever needs it.
   - Duchess's "when you gain a Duchy" is a `GameRule.GlobalAbilities`, as Trade Route's tokens
     are.
   - Noble Brigand's when-buy overrides `Trigger.onCardBought` itself: it's the only "when you buy
     this" so far. A `WhenBuyThis` convenience can come with the next one (the older Farmland).
     Both the play and the buy use `attack { }`, which is now an extension on any
     `PlayerScope`, not only a `Play`. Who it skips is `PlayerScope.isUnaffected`: a `Play`
     knows who revealed Moat or was protected by Lighthouse when it was played, and outside a
     play nobody is unaffected, since Moat and Lighthouse only work against a played Attack.
     `AttackScope<A>` keeps the caller's type as its `attacker`, so Cauldron's is still a `Play`.
     `attack` returns what the block gave for each victim.
   - `trashAndTrack(card)` returns the trashed card tracked in the trash, and `gain(Tracked)`
     gains it only if it hasn't moved since, for "gain the trashed cards" (Noble Brigand, Thief),
     instead of checking which zone it's in.
   Bots: they put Oracle's cards back if all are worth drawing (their own) or none are (another
   player's). None of these has a buy rule of its own, as they're used only when named.
   With that, Hinterlands is done. The older versions of Farmland, Haggler, Highway and Trader
   were planned as a fifth round, and dropped: see "Card versions".

## Dark Ages

The set has had no new edition, only errata, so it goes in one file, cards/DarkAges.kt, as the
cards read now (see "Card versions"): Hermit and Hovel as changed in 2022, Death Cart and Pillage
as changed in 2019, Procession and Counterfeit doubling only non-Durations. Band of Misfits moves
over from the previews, with its tests. It needs more from the engine than any set so far: new
types, Shelters in the starting deck, piles outside the Supply, and split piles (Ruins, Knights).
Rounds, by what each needs, the biggest engine changes last:

1. **Cards that need little:** Poor House, Vagrant, Sage, Forager, Storeroom, Wandering Minstrel,
   Armory, Altar, Ironmonger, Junk Dealer, Scavenger, Count, Mystic, Rebuild, Band of Misfits.
   New: the types Ruins, Shelter, Looter and Knight, declared now since Vagrant names two of them
   (no card has them yet).
2. **When-trash abilities and Reactions:** Feodum, Fortress, Catacombs, Hunting Grounds, Squire,
   Rats, Market Square, Beggar, Graverobber, Rogue, Procession, Counterfeit. New:
   - "Costing from $3 to $6" (Graverobber, Rogue, and later the Knights): a `Cost` with a lower
     bound as well as an upper one.
   - Rats' pile of 20: a card saying its own pile size, where `kingdomPileSize` now decides.
   - Market Square reacts from hand to one of your cards being trashed, as the stand-in in
     `WhenTrashAndDiscardTest` does already; Beggar is an `AttackReaction` that doesn't protect.
   - Squire's "gain an Attack card" can't reach a Knight until round 6, so its test uses another.
3. **Piles outside the Supply:** Spoils (Bandit Camp, Pillage), Madman (Hermit) and Mercenary
   (Urchin), each a `GameRule.PileOutsideSupply` like Joust's Rewards. New:
   - "Return this to its pile" (Spoils, Madman), a move back to `homePileOf`, which the
     lose-track rule stops if the card has moved ("If you do": Madman).
   - Hermit's "at the end of your Buy phase, if you didn't gain a card in it" (the window Treasury
     uses, and `gainedThisTurn(inPhase)`), then exchanging, as Trader does.
   - Urchin's "when you play another Attack with this in play, you may first trash this": a
     response to its own player's `AttackPlayed`, which `AttackReaction` leaves out.
4. **Shelters:** Hovel, Necropolis, Overgrown Estate, each player's three instead of the three
   Estates, chosen at random by how much of the kingdom is from Dark Ages, as Colonies are by
   Prosperity's share (and a `--shelters` option, like `--colonies`). They belong to no pile, so
   they can't be returned or exchanged (`homePileOf` is null). Hovel is a Reaction from hand
   when you gain a Victory card, like Watchtower.
5. **Split piles, with Ruins:** Cultist, Death Cart, Marauder (the Looters), and the five Ruins
   (Abandoned Mine, Ruined Library, Ruined Market, Ruined Village, Survivors). New:
   - A Supply pile of differently named cards, with its own name ("Ruins"): only its top card can
     be bought, gained or chosen, as `pileFor` already allows. A card's pile is the one it
     started in (Rules § "Split piles"), so `homePileOf` needs to know that, not go by name.
   - The Ruins pile is shuffled, and only its top card may be seen: the pile needs a visibility
     like `TOP_CARD`, and what each player sees (`Sight`, the remote `PlayerView`) follows it.
   - In the Supply if a Looter is in the kingdom, as many Ruins as there are Curses.
6. **Knights:** the ten Knights, a shuffled split pile. Card code is mostly shared: each reveals
   the top 2 of the others' decks, trashes one costing $3–6, and is trashed if a Knight was.
   Sir Vander has a when-trash ability, Dame Josephine is a Victory card too. New: the kingdom
   has a pile that isn't one card, which needed the Kingdom piles below first. The Knights pile
   is a `SplitPile` (cost $5, Action–Attack–Knight), and the ten share an abstract `Knight`
   class. `--cards` takes "knights", and a single Knight's name is an error saying so.

Round 1 is done. The new types are in `CardType`, with no cards yet but what Vagrant reads.
Rebuild names a card with a new `NameFor.SPARE`: the bots name their best Victory card, so the
others get rebuilt into it. Count asks which card to discard with one card in hand, as every
"discard N" does. Band of Misfits' tests stay in `BandOfMisfitsTest`.

Round 2 is done:
- "Costing from $3 to $6" is a `CostRange` qualifier, `AnyCard costing between(3, 6)`.
- `CardDef.pileSize` lets a card set its own pile's size (Rats).
- A `PlayOutcome` now has `played`, the card as that play tracked it, so Procession and Counterfeit
  trash the card they played twice only if it's still in play.
- Market Square and Fortress replaced the stand-ins in `WhenTrashAndDiscardTest`.
- Bots: Rats is on the balanced bot's list of cards it never buys (it must trash each time, and
  gains more Rats: the decks ended up all Rats). Altar, Forager, Junk Dealer and Rats are played
  only with junk in hand to trash, like Bishop. The bots never buy Counterfeit or Procession, and
  if they had one would play their best card with it, losing it: a smarter choice would need to
  know the card is trashed afterwards.

Round 3 is done:
- Spoils, Madman and Mercenary each declare their pile (`Spoils.Pile`), a
  `GameRule.PileOutsideSupply(Spoils, 15)` that the cards naming them list in `inGamesUsingThis`.
  Built from the card, the pile takes its name from it. They're in
  `NON_KINGDOM_CARDS`, through `DARK_AGES_NON_SUPPLY`.
- `gain(card)` by name now gains from a pile outside the Supply when the Supply has none
  (`Game.pileToGainFrom`), per the 2019 erratum: that's what "gain a Spoils" needs, and it lets
  Rats gain from Ferryman's pile too.
- `returnToPile(tracked)` puts a card back on its own pile, in the Supply or not, unless it has
  been lost track of. Such a pile now reads "the Spoils pile" in the log.
- Spoils is used up when played, so playing it is a real choice, unlike any other Treasure.
  When playing Treasures, Enter plays them all except Spoils, and with only Spoils left it plays
  nothing; naming it (or `all`) plays it. The list is a set of names in each client
  (`KEPT_BY_ENTER`, since replaced by the `treasures` setting's basic Treasures), not a flag on the card: it's how the console answers, not a rule of the
  game, and it keeps the card definitions and the protocol as they are. Cursed Gold (it gains a
  Curse) is the second, so Enter leaves it in hand too.
- Hermit's choice is the first to offer cards from two zones at once. The console and the Python
  client now list such a choice zone by zone ("Estate (your hand)"), so you can say which copy;
  a name two lines share then needs the number.
- Bots: Bandit Camp and Madman count as villages, Urchin as a cantrip. Urchin's trash for a
  Mercenary is always taken. The bot's Reward and Prize choice now looks for those cards by name,
  not for any non-Kingdom card, so a Madman in the trash (Lurker) isn't judged as a Prize.

Round 4 is done:
- `Game(usesShelters = true)` starts each player with Hovel, Necropolis and Overgrown Estate
  instead of the Estates. `startingDeck` is now nullable: null means the usual deck, Estates or
  Shelters.
- `decideShelters` decides it at random as `decideColonies` does, by Dark Ages' share of the
  kingdom; `--shelters` and `--no-shelters` override it, and the setup line says "With Shelters."
  The remote Welcome has `shelters` too, and the Python client prints the same line.
- `Game.cardsInGame` is now worked out once, at the end of setup, and fixed from then on: every
  card that can come up in the game, since no card is made later. It replaced
  `startingPileCards`, which missed the Shelters: the console's `cards` command, the Welcome's
  card book and naming a card all use it.
- Bots: Necropolis counts as a village; Hovel and Overgrown Estate are junk, to trash first.
  Hovel's trash is always taken. The Dark Ages bot games start with Shelters.

Round 5 is done:
- `GameRule.ShuffledSupplyPile` adds a non-Kingdom Supply pile that's shuffled and dealt from a
  larger set: `Ruins` is 10 of each Ruins, of which as many as there are Curses go in the pile,
  after the Curses. The pile is a `SupplyPile` with `Visibility.TOP_CARD`, which `Sight` already
  handled (a discard pile's rule), so the log names a Ruins gained from the top and nothing else.
  The console and the Python client name the card on top of a pile not named after it ("Ruins
  … (Survivors on top)", the card in its color). A question about the Supply (a buy, a gain)
  shows such a pile as its top card alone ("12) Survivors $0 10"), since that's the one to be had
  (`Slot.shown_name`; the pile's name only once it's empty): so `cards 12` and `details` tell what
  that card does, not the pile, and either name picks it ("survivors" or "ruins"). The same goes
  for Knights and the split piles (Catapult/Rocks). The `supply` command still names the pile.
- Each card's home pile is now the one it started in (`Supply.homes`), not the pile with its
  name, so a returned Ruins goes back to the Ruins pile. Knights will need the same.
- `gainFrom(rule)` gains the top card of a rule's pile ("each other player gains a Ruins").
- `cardsInGame` lists every kind a shuffled pile could have had, not only those dealt.
- The Ruins come with the Looter type, not with the three cards: `RULES_BY_TYPE` (in
  `AllCards.kt`) maps a type to the rules it brings to a game where any Kingdom card has it, as
  `inGamesUsingThis` does for one card, and `Game` adds both. By printed type, as the rules
  say for a pile. Fate, Doom, Liaison and the like will go there too.
- Bots: Ruins are junk (trashed first, Death Cart's choice too); Ruined Village counts as a
  cantrip. Survivors puts the cards back only if both are worth drawing. A bot test that
  replays an old random kingdom now chooses extra piles, since new cards change that kingdom.

Round 6 is done, and with it Dark Ages:
- The Knights extend an abstract `Knight` class with `knightAbility()`, what all ten do; each
  Knight's `effect` does its own part and then calls it, as the card reads. (Not the class
  calling each one's part: that would hide the order in the class.) Sir Vander adds
  `WhenTrashThis`, Dame Josephine `Victory`. The pile is `val Knights`, a shuffled `SplitPile`,
  declared before `DARK_AGES` since that list names it.
- `CardType` is declared in a natural order, the Base set's types then each later one as it came,
  and each has a `precedence`, the order it's printed in on a card: its place in the companion's
  `PRINTED_ORDER` list (it was a number per type, in tens, which was harder to read and to slot a
  new type into). Every card printed with
  several types agrees on one order, though Victory isn't always last ("Victory–Reaction":
  Tunnel) and Duration comes before Attack ("Action–Duration–Attack": Blockade, which printed
  wrongly before). `CardType.inPrintedOrder` sorts some; the Python client's `TYPE_ORDER`
  follows it.
- `--cards` takes "knights"; a single Knight's name is an error that says to choose the pile.
- The remote `welcome` has `piles`: the kingdom's piles that aren't cards (Knights), described
  as cards are, so the Python client's kingdom line shows "Knights $5". They're in its card book
  by name but not in its card list.
- The card summaries share the attack's words (a `const val`, so it's there whatever order the
  file's values are set up in), and `pileSummaryOf` says what's in a split pile.
- Bots: the balanced buy rules count cards from the same pile as copies, so two Knights of any
  kind are as many as they buy. Dame Molly is a village, Sir Bailey a cantrip. A victim made to
  trash one of two good cards trashes the cheaper.

Kingdom piles, done before Round 6: a kingdom is a list of `KingdomPile`s (`game/KingdomPile.kt`),
not `CardDef`s, since the Knights pile is ten different cards known by a Randomizer card.
- `KingdomPile` is what a kingdom is made of: a name, cost and types (the Randomizer's), the kinds
  of card in it, how it's dealt, whether it's shuffled, and its `inGamesUsingThis`.
- Nearly every Kingdom card extends `KingdomCard`, a `CardDef` that is its own pile (copies of
  itself, its `pileSize`). The cards that come with others (Spoils, Ruins, Prizes, Shelters) and
  the basic cards stay plain `CardDef`s, so they can't be put in a kingdom: that's now a compile
  error rather than a check in `Game`.
- A `SplitPile` is a pile of differently named cards, not a card itself. Its cards are Kingdom
  cards in the rules' sense but not `KingdomCard`s, so `--cards` can't name one of them.
- `inGamesUsingThis` and `pileSize` moved from `CardDef` to the kingdom side, since only a pile
  in the kingdom brings rules. `rulesOf(pile)` adds what its cards' types bring.
- Questions about a pile's type and cost follow the Randomizer (Rules § IV, "Pile type and
  cost"): each `SupplyPile` keeps its `types`, and Trade Route's setup reads those rather than the
  top card's. Extra piles are chosen by the pile's printed cost, and Young Witch's Bane check is
  "a card from the Bane pile" (`fromPile`), which for a split pile is any card in it.
- The set lists and `ALL_KINGDOM_CARDS` are lists of piles; `EVERY_CARD` (in `AllCards.kt`) is
  every card there is, for naming one.
- Kotlin's `List` is covariant (`List<out E>`), so a `List<KingdomCard>` is a `List<KingdomPile>`
  and the tests' `kingdom = listOf(Smithy, Militia)` needed no change.

`OLD_Dominion/src/dominion/DarkAges.java` has the Java version of the set, to look at for how
the trickier cards (Knights, Ruins, Hermit) were approached, not to copy.

## Adventures

The set has had no new edition, only errata (Bridge Troll, Caravan Guard, Haunted Woods, Swamp
Hag, Champion, Mission, Page, Relic and Travelling Fair have earlier versions), so it goes in one
file, cards/Adventures.kt, as the cards read now. Distant Lands moves over from the previews.
It's 30 Kingdom cards, 10 Traveller upgrades outside the Supply, 20 Events, and 9 kinds of
player token. Most of what's new is engine: Events are the first things bought that aren't cards,
and the tokens are the first things a player owns that sit on Supply piles. Rounds, by what each
needs, the biggest engine changes last:

1. **Cards that need little** (done): Treasure Trove, Magpie, Lost City, Port, Raze, Artificer,
   Miser, Storyteller, Amulet, Dungeon, Gear, Haunted Woods, Swamp Hag, Messenger, Giant, Ranger.
   As built:
   - Port's second Port is a gain whose own when-gain doesn't trigger: `gainWithoutItsWhenGain`,
     which marks the `CardGained` occurrence, and `WhenGainThis` skips a gain so marked. The
     rest of the gain is ordinary (other cards' when-gain responses, Watchtower).
   - Haunted Woods and Swamp Hag are Corsair's pattern: the attack sets up a `whenGains` on the
     attacker's `untilNextTurn`, for the victim, `onlyIfBought`.
   - The bots: the new Actions have roles (all but the attacks and Miser are non-terminals; Lost
     City and Port are villages), Amulet trashes junk or takes $1, Miser stashes Coppers until
     the mat has 2, and Storyteller is played after the other non-terminals. Turning an Urchin
     into a Mercenary now waits for room in the deck for another terminal (the rule buying one
     uses, now `roomForAnotherTerminal`). `BotHealthTest` counts a card stranded on consecutive
     turns once, since Haunted Woods puts the stranded card back on top each time.

   Planned:
   - The Journey token (Giant, Ranger; Pilgrimage later): face up or down, a player extension
     that starts face up.
   - "Gains a card they bought" (Haunted Woods, Swamp Hag): a when-gain that knows the gain came
     from a buy.
   - Messenger's "the first card you gain in your Buy phase": the turn's gains by phase, as
     Hermit's check already reads them.
   - Miser's Coppers on the Tavern mat, which is already a field (Distant Lands).
2. **Durations that last, and a Reaction that plays itself** (done): Hireling and Caravan Guard.
   As built:
   - Hireling: `Play.atStartOfEachTurn`, a `Lifetime.Unlimited` ability whose behavior,
     `AtStartOfEachTurn`, isn't once-only. Like any Duration's ability it keeps its card in play
     (and a throne-room that played it) for as long as it lasts, which is for good unless the
     card is lost track of. It has no next-turn check, so one set up during the start of a turn
     starts then: the window looks for responses again after each one resolves.
   - Caravan Guard's Reaction is Guard Dog's, so it became an interface both cards use,
     `PlaysItselfOnAttack`, beside `AttackReaction` (the revealing kind). Its later +$1 keeps it
     in play through the attacker's Clean-up with no new code: Clean-up keeps every player's
     cards that abilities still to come hold.
3. **Reserve cards, calling** (done). As built:
   - `PlayerScope.mayCall(card) { … }` is "you may call this, to …": a response, while the card
     is on the Tavern mat, that moves it into play (`MoveReason.CALL`, logged "Alice calls
     Guide") and then runs the rest as a play of the card. It isn't a play: no Action, no
     `CardPlayed`, not counted. Running it as a `Play` gives it the bonuses and a handle to the
     card, so Royal Carriage's call is `playAsThroneRoom(…, firstIsReplay = true)`, which keeps it
     in play beside a Duration it replays.
   - The response window asks the cards on each player's Tavern mat too, and `Trigger` gained
     `onCardPlayed` and `onBuyPhaseEnded`. Each card overrides the one its call window needs.
   - Distant Lands moved here from the previews. Wine Merchant is a plain optional response
     that discards it from the mat.
   - Bots call when it helps (`HeuristicBot.wantsToCall`): Coin of the Realm only when out of
     Actions with one to play, Royal Carriage for a card costing $4 or more, Duplicate for
     anything but junk and Copper, Guide for a hand with no Action and less than $4, Ratcatcher
     and Transmogrify with junk to trash.

   Planned: Distant Lands moves here; Coin of the Realm, Royal Carriage,
   Duplicate, Guide, Ratcatcher, Transmogrify, Wine Merchant. New: calling a card, moving it from
   the Tavern mat into play without playing it, offered at a window while it's on the mat:
   after you play an Action (Coin of the Realm, Royal Carriage), when you gain a card (Duplicate),
   at the start of your turn (Guide, Ratcatcher, Transmogrify), at the end of your Buy phase
   (Wine Merchant). Several at one window are resolved in the order the player picks, as
   start-of-turn Durations are. Royal Carriage replays the Action only if it's still in play: the
   lose-track rule.
4. **Travellers, Bridge Troll, Relic** (done). As built:
   - `Traveller` (a `Trigger`, beside `WhenDiscardThis`) has the card's `upgrade` and offers the
     exchange on a `CardDiscarded` from play by its owner, in Clean-up too (`WhenDiscardThis`
     skips Clean-up; Clean-up already discards play one card at a time, each with a window). It's
     offered only while `canExchange` holds, so a card moved by another when-discard ability
     isn't. The new `CardType.TRAVELLER` prints after Attack.
   - Page and Peasant name their lines' piles in `inGamesUsingThis`, 5 cards each
     (`PileOutsideSupply`); the upgrades are plain `CardDef`s, listed in `TRAVELLER_UPGRADES`
     among the non-Kingdom cards. Disciple has the Traveller type but no exchange until Teacher.
   - "Gain a copy" is `PlayerScope.gainCopyOf`, from the Supply only (Rules § "Gain a copy"), and
     the cards that say it (Mint, Talisman, Ambassador, Jester, Messenger, Duplicate) use it now,
     so none of them takes a card from a pile outside the Supply.
   - Champion: `Play.forRestOfGame { … }`, a `Lifetime.Unlimited` block, with
     `protectFromAttacks()` and `firstGetWhenPlaying(ActionCard, Bonus.ACTIONS)`, a new modifier
     (`PlayBonus`) that `Turn.resolve` applies right after the play is recorded, before
     Reactions and the card's instructions. Round 6's +1 Action token will be one too. As a
     Duration's ability it keeps Champion in play for good.
   - The tokens (game/Tokens.kt): `MinusCoinToken` and `MinusCardToken`, player extensions with
     one flag each, shown in the status while in effect. `Turn.giveBonus`, which spent Coffers go through too, takes the
     −$1 off +$1 or more; `Game.draw` takes the −1 Card off the count before drawing, so no
     shuffle happens for it. Both log as `GameEvent.MinusTokenChanged`.
   - The bots always exchange (it's the card's own response), and treat Page, Treasure Hunter,
     Fugitive and Champion as non-terminals and Disciple as a throne-room. They don't buy Page
     or Peasant much yet.

   Planned: Page (Treasure Hunter, Warrior, Hero, Champion) and Peasant (Soldier,
   Fugitive, Disciple; Teacher waits for round 6). New:
   - "When you discard this from play": a when-discard window in Clean-up, where a Traveller may
     be exchanged (`Game.exchange`, as Trader and Hermit do) for the next card in its line.
   - The upgrades' piles are outside the Supply (`GameRule.PileOutsideSupply`, as Spoils), set up
     when Page or Peasant is in the kingdom. Their cost's `*` is only a reminder.
   - Champion: for the rest of the game, other players' Attacks don't affect you (as Lighthouse,
     with no end), and +1 Action before each Action you play.
   - Small tokens a player takes: the −$1 token (Bridge Troll; Ball later), which takes $1 off
     the next +$ they get, and the −1 Card token (Relic; Raid, Borrow later), which takes a card
     off the next draw. Both are player extensions.
5. **Events** (done). As built:
   - `Event` (game/Event.kt): a name, a cost, a `Limit` (none, once per turn, or once per game
     by each player, for Seize the Day later), and `onBuy`, run in an `EventScope`, a
     `PlayerScope` with the turn's Buys and $, and `thisTurn`, `during(extraTurn)` and
     `takeExtraTurn` for what lasts. Those abilities have no card (`source = null`) and are named
     after the Event. The log's entries stay `GameEvent`, in `Game.log`.
   - `Game.events` is the game's Events. Without any, `Turn.buyPhase` asks the card question as
     before. With them it asks `Decider.chooseBuy`: a `BuyChoice` of cards and Events, answered
     with a `Purchase` (`OfCard` or `OfEvent`) or none. Its default asks the card question, so a
     decider that doesn't know Events (Big Money) never buys one.
   - Buying one takes a Buy and its printed cost, is kept in `TurnRecord.eventsBought` (which
     `Game.canBuy(player, event)` reads for the limit), and is logged as
     `GameEvent.EventBought` ("Alice buys the Event Expedition"), with no `CardBought`.
   - Two new modifiers: `CleanUpExtraDraw` (Expedition, on top of whatever Clean-up draws, Outpost's 3
     too) and `CardBuyingBan` (Mission's extra turn, which `Game.canBuy` reads). Mission's extra
     turn has Outpost's condition, and the ban lasts `during` it.
   - Setup: `buildKingdom` with Events to deal shuffles them in with the piles and deals until
     the kingdom is full, keeping at most `MAX_EVENTS` (2), named ones included. With none to
     deal it's the old shuffle, so seeds replay as before. `--cards` takes Event names
     (`parseKingdomNames`), and `--sets` deals the expansions' Events (`EXPANSION_EVENTS`).
   - The console's buy question lists the Supply's cards, then the Events ("Expedition $3
     (Event)"), and takes one by number or name; `supply` and `cards` end with the Events.
   - The protocol is version 2: `Ask.Buy` (cards, and `OfferedEvent`s), answered with
     `ClientMessage.Buy` (a card's id or an Event's name, or neither), and the welcome describes
     the Events (`events`, as `CardInfo`s of the type "Event"). The Python client mirrors the
     console.
   - Bots: `BuyRules.eventToBuy` is asked only when no card is worth buying. The balanced bot
     buys Alms when it would gain a card, or else Expedition; Big Money buys none.

   Planned: Alms, Ball, Bonfire, Borrow, Expedition,
   Mission, Pilgrimage, Quest, Raid, Save, Scouting Party, Trade, Travelling Fair. New:
   - An Event is a definition like a card's, with a cost (never changed: not by Bridge) and a
     buy ability, but no copies and no pile. The game has a list of the ones in it.
   - Buying one uses a Buy and $, in the Buy phase, instead of a card. "Once per turn" and "once
     per game" limit buying it, not paying for it.
   - The buy question offers cards and Events together, so the console, the remote protocol and
     the Python client learn a choice that isn't only cards, and both clients list the Events with
     the Supply.
   - Setup: Events come up at random as the rules suggest, dealt in with the Randomizers until 10
     Kingdom piles, at most 2 of them; `--cards` takes Event names too.
   - Mission: an extra turn (as Outpost), in which cards can't be bought, and not a third in a
     row. Expedition: more cards in the next hand (Outpost's `drawInCleanUp`). Save: a card set
     aside until the end of turn, after drawing.
   - Bots: Big Money ignores Events; the balanced bot buys a few with spare Buys.
6. **Tokens on piles** (done). As built:
   - `PileToken` (game/Tokens.kt): the six kinds, the four "+" ones with their `Bonus`. Where a
     player's are is a player extension, `PileTokens`. `PlayerScope.moveToken` puts one on a pile:
     given, or chosen among `actionSupplyPiles` (the Action Supply piles by their type, empty
     ones too). Logged as `GameEvent.PileTokenMoved`.
   - What the tokens do isn't kept anywhere: `Game.abilitiesInEffect` works it out each time from
     where they are (`pileTokenAbility`), as it does a rule's abilities. A "+" token is Champion's
     `PlayBonus` for cards from its pile, given in `Turn.resolve` before Reactions; the −$2 cost
     token is a `CostChange`, said only while it's its owner's turn; the Trashing token is a
     `whenGains` for cards from its pile. "From its pile" is a new `CardSpec`, `fromPile(pile)`
     for a `SupplyPile`, which goes by the pile a card belongs to (`homePileOf`).
   - Choosing a pile is an option whose value is a `PileForToken` (token and pile), so a bot can
     judge it: the pile it has the most cards from, then the one it wants most. Teacher's
     choice of token offers the `PileToken`s themselves.
   - Teacher is Disciple's upgrade (its pile comes with Peasant's), called as Guide is.
   - The Supply listing and the view's pile notes say whose tokens are on each pile ("Alice's +1
     Card token", `pileTokenNotes`), and each player's status lists their own. No protocol change:
     the notes were already sent, and the log entry is a new kind of event, which clients show by
     its text.
   - Bots: Teacher is called when there's a pile with none of its tokens and cards it owns; with
     no card worth buying, the balanced bot buys a token Event for a token it hasn't put out, if
     it has Actions.

   Planned: Lost Arts, Pathfinding, Seaway, Training, Ferry, Plan, and Teacher. New:
   - A player's +1 Card, +1 Action, +1 Buy and +$1 tokens, each on at most one Action Supply pile
     (an empty one too), a before-play ability for that player: "you first get" the bonus, before
     other players' Reactions to an Attack. Tokens stay when cards leave the pile, and one moves
     when it's put somewhere else.
   - The −$2 cost token (Ferry): cards from its pile cost $2 less on its owner's turns.
   - The Trashing token (Plan): when its owner gains a card from that pile, they may trash a card
     from their hand.
   - The Supply listing and the view show whose tokens are on each pile.
7. **Inheritance and the Estate token** (done). As built:
   - The plan below was wrong about whose Estates change: during the turns of a player with their
     Estate token out, *every* Estate in the game is a Command Action, anyone's, wherever it is
     (Your Estate token). So an Estate's types depend only on whose turn it is, and every copy
     has the same ones: `Game.typesOf(CardDef)` adds Action and Command for Estate while the
     current player has an `EstateToken` (game/Tokens.kt: a player extension with the set-aside
     card). The Supply pile's types stay the printed ones. `Game.lastingTypesOf` leaves this out,
     and the remote view's `typesNow` tells clients when Estates are Actions.
   - `isPlayable` also lets an Action by types alone be played, and `Turn.instructionsFor`, the
     place kept for instructions that aren't the card's own, gives such an Estate its: play the
     card with its player's Estate token, leaving it there (`playLeavingIt`, Band of Misfits'
     mechanism), or nothing if that player has none.
   - `PlayerScope.moveEstateToken` sets the card aside face up in a zone of the player's, so it
     stays theirs and scores, and logs `GameEvent.EstateTokenMoved` (protocol event
     `estateTokenMoved`). The status shows it.
   - Inheritance's choice has a `Purpose` of its own, `INHERIT`, so a bot picks the card for its
     Estates (a non-terminal, then the dearest) rather than junk to set aside. A bot judges an
     Estate it may play as the card it plays, and buys Inheritance, with nothing better, while it
     has 3 Estates or more.

   Planned: set aside a non-Command, non-Duration Action from the
   Supply costing up to $4, and put the Estate token on it. During its owner's turns, their Estates
   are also Command Actions that play that card, leaving it there (Band of Misfits' mechanism).
   It changes the types and abilities of every Estate its owner has, wherever it is, only on
   their turns: the first ability that changes a card's types for one player and not another.

Decided for round 5: an Event is an `Event` in the code, as the players see it. `Game.log` is the
event log, and `GameEvent` its entries.

## Empires

The set has had no new edition, only errata (Capital, Mountain Pass and Tax among them), so it
goes in one file, cards/Empires.kt, as the cards read now. It's 24
Kingdom piles (five of them split piles of two cards each, and Castles, a pile of 8 different
cards), 13 Events and 21 Landmarks. What's new is mostly engine: Debt, a third part of a cost;
split piles whose top card changes; VP tokens on piles; and Landmarks, which change scoring or a
rule for the whole game. Rounds, by what each needs:

1. **Debt, and the cards that need only Debt** (done): City Quarter, Engineer, Royal
   Blacksmith, Overlord, Capital; the Events Annex, Triumph and Wedding. As built:
   - A cost is a value now, `Cost` (game/Cost.kt: $, Potions, Debt), and `Game.costOf` returns
     one. `CostRelation` moved there with it, comparing every part. The `CardSpec` qualifier that
     was `Cost` is `CostLimit`, so that the value could have the name. Code that means only the $
     reads `.coins` ("costing $3 or more", "+$ equal to its cost", Forge's sum), as the rules say
     such text does.
   - `CardDef`, `KingdomCard` and `Event` take `debt`. A card with Debt in its cost has no
     `printedCostIn` coins (it can't be Young Witch's Bane, and so on). The whole printed cost was
     `fullPrintedCost` at first; since round 3, `printedCost` itself is a `Cost` (see there).
   - `Player.debt`, a field like Coffers. `plusDebt` takes it, for the controlling player under
     Possession. Buying takes the Debt in the cost after `Bought` is logged; `Game.canBuy` is
     false for every card and Event while the player has any.
   - Paying off is `Answer.PayOffDebt`, an `Instead` answer like `SpendCoffers`, at any question
     on your own turn, up to `Game.debtPayableBy` (your Debt or your $, whichever is less). Since
     there's no buy question while you have Debt, the Buy phase asks how much to pay off before
     each buy (`offerToPayOffDebt`, an amount question whose numbers mean `DebtPayment`s); and
     Clean-up asks once more at the very end, for Capital's Debt. Neither asks without Debt and $.
   - Capital's Debt is `WhenDiscardThisFromPlay`, beside `WhenDiscardThis` and `Traveller`: a
     mandatory response to a discard from play, in Clean-up too.
   - Annex's choice has a `Purpose` of its own, `LEAVE_IN_DISCARD` ("Leave … in your discard
     pile"): the bot leaves junk and Victory cards.
   - Protocol 7: the question's `debt` (how much could be paid off instead), the reply
     `payOffDebt`, the events `debtTaken` and `debtPaidOff`, and each player's `debt` in the view.
     The Python client has `debt N` (alone, all it can), and shows Debt in the status; the Kotlin
     console only shows it.
   - The bots pay off all they can when asked, and buy a card with Debt in its cost only with $
     enough left to pay it all off at once, so they never sit with Debt. Debt counts as $ in what
     a card is worth to them (`worthOf`). They don't buy these Events yet.
2. **Cards and Events that need little** (done): Archive, Chariot Race, Charm, Crown,
   Enchantress, Forum, Groundskeeper, Legionary, Sacrifice; the Events Advance, Banquet,
   Conquest, Delve, Dominate, Ritual, Salt the Earth, Windfall. As built:
   - Archive: a new `Lifetime.WhileAnyIn(zone)`, for an ability that lasts while cards are left
     in a zone, across turns; `Play.atStartOfEachTurnWhileAnyIn` uses it with the start-of-each-
     turn behavior, and keeps the card (and a throne-room that played it) in play that long. Its
     cards are in a zone of their own, face down (`newFaceDownZone`), one per play.
   - Enchantress: a modifier, `FirstPlayReplaced`, set up for each victim until the attacker's
     next turn (`replaceFirstPlay`), as Haunted Woods' ability is. `Turn.instructionsFor` reads
     it: the first card it allows that the victim plays on their own turn follows its
     instructions instead of the card's. Ways and Highwayman will substitute there too.
   - Charm: "the next time you gain a card" is `whenGains(nextTimeOnly = true)`, a once-only
     ability. The trigger window now treats every once-only ability as used up as soon as it
     triggers (`Abilities.spend`): it still resolves for what set it off, but nothing else can set
     it off meanwhile, in a window that one opens. So two Charms both answer the first gain, not
     one the gain the other made.
   - Chariot Race: `plusCards` returns what it drew, for "+1 Card, revealing it".
   - Crown is an `Action` and a `Treasure`, and looks at the phase: a Treasure in the Buy phase,
     an Action otherwise. The bots treat it as a throne-room, keep it for the Buy phase when they
     have no other Action, and play it first among Treasures; the Python client's Enter plays it
     before the other Treasures, and in the Action phase a lone Crown isn't "play all Treasures".
   - The bots' card roles have the new Actions (City Quarter is a village); Archive's choice of
     card takes the best one first. They still don't buy Events.
   - `BotHealthTest` now counts an Action left in hand only when the bot had no Actions left: one
     kept on purpose (Forager with nothing to trash, Crown for the Buy phase) isn't stranded. With
     more cards, its sample of kingdoms changed, and the held-back ones had tipped it over 10%.
3. **Split piles and Castles** (done): Encampment/Plunder, Patrician/Emporium, Settlers/Bustling
   Village, Catapult/Rocks, Gladiator/Fortune, and Castles (8 different cards, in cost order,
   each its own card). As built:
   - `SplitPile` (Knights) already held different cards, with the Randomizer's name, cost and
     types, and homes for its cards; these piles just aren't shuffled. A private `splitPile(top,
     bottom)` in Empires.kt makes the five two-card piles, named "Top/Bottom". The cards are plain
     `CardDef`s, as the Knights are: only the pile is a `KingdomPile`.
   - `SplitPile`'s cards are a function of the number of players, as `PileOutsideSupply`'s are,
     written as a block after the parentheses: the Castles have one of each with 2 players. Its
     `kinds` are every card it gives for 2 to 6 players (`PLAYER_COUNTS`). It isn't `shuffled`
     unless it says so, as only the Knights do.
   - `CardType.CASTLE`, after Victory in the printed order, and `isCastle` among the card queries.
   - New in the scopes: `Play.setAsideSelf` (Encampment, then `returnToPile` at the start of
     Clean-up), `Play.doubleCoins` (Fortune, which isn't +$, so no bonus change or −$1 token
     touches it; "if you haven't yet this turn" is a turn extension, `Fortune.Doubled`), and
     `PlayerScope.onTopOfItsPile` (Gladiator trashes a Gladiator only if one is on top).
   - Catapult's two effects are two `attack` blocks, so every other player gains a Curse before
     any discards.
   - The view sends `cards`, top first, for a Supply pile of different cards that isn't shuffled,
     as it did for piles outside the Supply (now top first there too); the Python client lists
     them under the pile. Choosing a kingdom, the card a split pile is named after first chooses
     it ("encampment"); the other card still says to choose the pile.
   - `CardDef.printedCost` and `KingdomPile.printedCost` are a `Cost` now, all of it, rather than
     the $ as an `Int` beside `potion` and `debt` (and `fullPrintedCost`, which put them together):
     the parts were passed on separately, and a split pile kept only the $. A card is still declared
     with the three apart (`CardDef("Familiar", 3, potion = true)`), as it reads; the constructor
     makes the one `Cost`. Code that means the $ reads `printedCost.coins`.
   - The bots: the new Actions have roles (Encampment and Bustling Village are villages), Plunder
     and Rocks are valued like Silvers with something extra, and the balanced bot leaves the
     Castles and Fortune alone, which want planning it doesn't do. They don't buy the $2 Actions,
     as with any Action under $3.
4. **Tokens on piles** (done): the Gathering cards (Farmers' Market, Temple, Wild Hunt) put VP
   tokens on their own piles, and Tax puts Debt tokens on piles at setup and when bought. Tax is
   its current version, which goes by gaining in the Buy phase. As built:
   - `CommonToken` (VP, DEBT) in Tokens.kt: the tokens nobody owns, put on Supply piles. A pile's
     are only a count of each, a pile extension, `CommonTokensOnPile`, whose `shown` puts them in
     the pile's notes ("1 VP, 2 Debt"). The Landmarks of round 5 will put VP on piles the same way.
   - In the scopes: `pileOf(card)` ("the Temple pile", the pile the card belongs to), `tokensOn`,
     `addTokens(1, CommonToken.VP, to = pile)` and `takeTokens(CommonToken.VP, from = pile)`,
     which takes them as +VP or +Debt. On no pile (a card whose pile isn't in the game) they do
     nothing. Card code names the token in full, `CommonToken.VP`, not a bare `VP`.
   - The log: `TokensAdded`, and `VpTokensTaken` and `DebtTaken` say which pile they came from.
     Protocol 8, for the new `tokensAdded` event and the events' `from`.
   - Events can bring game rules now (`Event.inGamesUsingThis`), as piles do: Tax's setup and its
     gain ability. `Game.rulesFrom` names the source of each, a pile's or an Event's name.
   - `CardType.GATHERING`, which has no rules of its own.
   - EmpiresTest leaves Tax out of its Events, since it would put Debt on everything it buys.
   - The bots: Wild Hunt takes the Estate once its pile has 3 VP or more. They don't buy Tax, and
     don't count Tax's Debt as part of a card's price, so they sometimes end a turn in Debt and pay
     it off on the next.
5. **Landmarks** (done): the scoring ones (Bandit Fort, Fountain, Keep, Museum, Obelisk, Orchard,
   Palace, Tower, Triumphal Arch, Wall, Wolf Den), and those that change a rule or give VP as
   things happen (Aqueduct, Arena, Basilica, Baths, Battlefield, Colonnade, Defiled Shrine,
   Labyrinth, Mountain Pass, Tomb). They're dealt like Events, and the view lists them. As built:
   - `Landmark` (Landmark.kt): a name, the VP put on it at setup (`vpPerPlayer`), the game rules it
     brings (`inGamesUsingThis`, as a pile's and an Event's: setup and abilities that last all
     game), and what it scores (`ScoringScope.victoryPoints()`). Each is an `object` in Empires.kt.
   - `Landscape`, a sealed interface over `Event` and `Landmark`: what's dealt beside the kingdom.
     `--cards` names either, `--sets` brings an expansion's, and a random game gets up to 2
     of them together (`MAX_LANDSCAPES`, was `MAX_EVENTS`; `parseExpansionLandscapes`, was
     `parseExpansionEvents`, now for either).
   - `--events`, `--landmarks` and `--landscapes` (LandscapeLimits.kt) set how many, each a
     number or a range as a string kept as typed (`CountRange`: "2", "0..2", "..1", "1.."; `..`
     rather than `-`, which would look like an option). `--landscapes` limits the total, the others
     their own kind; named cards count. The counts are decided first, then the cards: a total
     within the limits, then Events within what's left for Landmarks. With none given the old deal
     (a shuffle of the cards and landscapes together, up to 2) is untouched, so old seeds replay;
     with any, the deal is different, so `setupWords` shows them and they go with the seed.
     Without `--landscapes`, the most is 2, or what `--events`/`--landmarks` need if that's more
     (`--events 3` deals 3); with it, its range is final, and an open end goes as far as 2 (or its
     own minimum). Limits no game can meet (more named than allowed, more than the pool has) are
     refused when the game is set up (`GameSettings.checkedLandscapeLimits`).
   - The VP on a Landmark are kept by the game (`Game.vpOn`), and in the scopes `takeVp(2, from =
     Arena)` (all of them with no amount) and `moveVp(from = pile, to = Aqueduct)`. Taking from a
     Landmark with too few takes what's there.
   - New ability timings for game rules: `atStartOfEachBuyPhase` (with a new occurrence,
     `BuyPhaseStarting`, right as the Buy phase starts), `atEndOfEachTurn`, and `whenTrashes`
     (Tomb: when a given player trashes a card, which `whenTrashed` couldn't say).
   - Mountain Pass's auction is `eachPlayerBids(most = 40, prize)`: a general "each player in turn
     order bids or passes" that gives the high `Bid`. Each bid is an amount question (each number
     a `BidOption` to a bot) above the high bid so far, which can be passed.
   - Obelisk's pile, chosen at setup, is a game extension (`Obelisk.ChosenPile`) that shows in the
     game's notes. `Game.atRandom` picks from the game's own `Random`, so a seed gives the same pile.
     It can be named instead (`--setup Obelisk:ThroneRoom`). It has its own rule,
     `GameRule.SupplyPileChoice`, rather than being an `ExtraKingdomPile`: it adds no pile, but
     chooses among the Supply's own (the Ruins too), by name, once the Supply is built.
   - Scoring: `ScoringScope.total()` adds the Landmarks', and the end of the game shows "N from
     VP tokens, M from Landmarks". The scope gained `otherPlayers`, `count(card, owner)` and
     `pileOf(card)` for Keep and Obelisk.
   - Possession: VP tokens the possessed player would take go to the possessing one now, as the
     current version says (Coffers still stay with the possessed player).
   - The log: `VpTokensTaken` says which Landmark, `VpMoved` (pile to Landmark) and `BidMade`.
     Protocol 9: the welcome lists the Landmarks (as cards with the type "Landmark" and no cost),
     a game in the hub's list names them, and the view has the VP on each (`landmarkVp`).
   - The Python client shows them after the Events: in the setup, `supply` (with their VP) and
     `cards`, in the Victory cards' green; the menu names them.
   - The bots: they discard a dead Action to Arena (one in hand in the Buy phase, so no use any
     more), and bid on Mountain Pass up to 6 Debt. They don't plan for the scoring Landmarks.
6. **Villa and Donate** (done): Villa goes back to the Action phase when gained in the Buy phase,
   and Donate happens at the start of the next turn, before anything else then (its current
   version; the old one happened after the turn). As built:
   - A turn's Action and Buy phases repeat while the Buy phase ends back in the Action phase
     (`Turn.take`). `PlayerScope.returnToActionPhase` changes the phase at once, and the Buy
     phase's loops stop at their next step, so what's resolving still finishes; then the Buy
     phase ends as usual (`BuyPhaseEnded`). The log says "returns to their Action phase"
     (`PhaseStarted.returning`; protocol 10).
   - Each time the phase is set counts as a new phase (`TurnRecord.phase`'s setter numbers them),
     and a gain keeps which one it was in: `gainedBy(player, inPhase)` means the latest time that
     phase came, so Treasury's, Hermit's and Merchant Guild's "in it" is that Buy phase. Their
     end-of-Buy-phase abilities (`AtEndOfBuyPhase`) aren't once any more: at the end of each.
   - "At the start of your next turn, first" is its own occurrence, `TurnStartingFirst`, before
     `TurnStarting`, so nothing else answers it. Events set it up with
     `atStartOfNextTurn(first = true)` (`AtStartOfNextTurn`, for an ability with no card).
   - Villa's when-gain ability doesn't set `movesThis`: moved first by Watchtower, the rest of
     it still happens.
   - The bots count Villa as a village. They don't buy Donate.
   - Moving many cards as one: `Game.moveAll(cards, to)` records a move for each card (each is
     tracked and seen on its own) with the same `together`, which the log tells as one move.
     `putAllIntoHand` (Donate's deck and discard pile, Adventurer's Treasures),
     `putDeckIntoDiscardPile` and `shuffleIntoDeck` go through it.
   - Card code always runs during a turn, now that the errata moved Donate and Mountain Pass into
     one: between turns only extra turns start. So `PlayerScope.turn` is the turn being played,
     never null, and fails outside one (`Play` and `EventScope` say theirs); `isYourTurn`,
     `gainedThisTurn`, the bonuses and gaining use it, with no "between turns" fallbacks.
     `Game.currentTurn` stays nullable, for what's worked out at any moment: costs (Peddler, the
     Estate token), the table view sent to remote players (in the lobby, between turns, after the
     game), and the bots. Tests that gain or discard outside a `CardTest` begin a turn first.
   - No start phase. The start of the turn isn't a phase in the rules but a moment at the
     beginning of the Action phase, when start-of-turn abilities happen (§ III, "Basic timing
     rules"); the `TurnStarting` occurrences are that moment. So `Phase` is only Action, Buy and
     Clean-up, a turn begins in its Action phase (and logs it starting before the start-of-turn
     abilities), and there's no "counts as the Action phase" to ask (Footpad).

## Nocturne

Built in rounds, all five done. The set has had no new edition, only errata (Crypt and Tracker in
2022; Necromancer's and Idol's texts reworded without changing them), so it goes in one file,
cards/Nocturne.kt, as the cards read now. It's 33 Kingdom cards; 8 cards outside the Supply in
5 piles (Imp, Ghost, Will-o'-Wisp, Wish, Bat) and 3 Zombies that start in the trash; 7 Heirlooms;
12 Boons and 12 Hexes; and 3 States, two of them two-sided, so 5 States in all.

What's new is mostly engine:
- **A fourth phase.** Night comes between Buy and Clean-up, and 17 cards have the Night type.
  Night cards aren't Actions, so Village and Throne Room don't touch them.
- **Boons and Hexes.** These are face-down decks of abilities that are not cards. They have a
  discard pile of their own, nobody owns them, and they are never in play. A card says "receive
  a Boon": you take the top one, follow it, and discard it, unless the Boon says to keep it until
  Clean-up.
- **States.** A player holds one and is affected while holding it. Two-sided States flip over,
  and Lost in the Woods is taken from whoever has it.
- **Heirlooms.** Each one replaces a Copper in every starting deck, and belongs to no pile, as
  Shelters don't.
- **Smaller pieces:** cards gained to your hand, Spirit piles that several cards share,
  Zombies that start in the trash, and a card turned face down in the trash for the turn
  (Necromancer).

The rounds below are ordered by what each needs, starting with the phase, since half the set
uses it. Boons come before Hexes, and Hexes bring States with them. Every round extends the
protocol, the Python client, the encyclopedia, the log and the bots for what it adds, as the
Empires rounds did.

1. **The Night phase, and the Night cards that need only it.** Night Watchman, Ghost Town, Den of
   Sin, Guardian, Cobbler, Monastery, Crypt, Raider, Devil's Workshop with Imp, and Exorcist with
   Ghost and Will-o'-Wisp (the three Spirit piles). New:
   - `Phase.NIGHT`, after the Buy phase ends (and so after its end-of-Buy-phase abilities),
     before Clean-up. There's a Night phase only in games with a Night card (*Night cards*: "When
     Night cards are in the game"), including cards outside the Supply, so other games' logs and
     replays stay as they are. The phase asks the player to play one Night card at a time, since
     each may change the hand.
   - `CardType.NIGHT`, printed after Treasure and before Duration ("Night–Duration–Attack"), and
     `isPlayable` by phase: Night cards in the Night phase, Actions in the Action phase. Werewolf
     (round 5) is both and can be played in either.
   - "This is gained to your hand" is `gainedInsteadOfDiscardPile`, as Nomad Camp's deck is. A
     gain to another place still goes there (*Gain to your hand/deck*: Artificer puts it on your deck).
   - Ghost plays the set-aside Action twice at the start of your next turn, as a throne-room
     does, from where it was set aside. It stays in play as long as a Duration it played does.
     Crypt is Archive's `atStartOfEachTurnWhileAnyIn`, and only non-Duration Treasures (2022).
   - Spirit piles are `PileOutsideSupply`. Several cards bring the same one (Devil's Workshop and
     Tormentor bring Imp, Exorcist brings all three), so one pile is set up per name.
     "A cheaper Spirit from one of the Spirit piles" needs a spec for those piles.
   - In the protocol, the new phase and the Night play question. The Python client gets a Night
     prompt and autoplay for it.
   - The bots: when to play each Night card (Monastery after the Buy phase's gains). Which
     Night cards each buy rule wants.

   **Done.** As built, it differs from the plan in a few places:
   - No `isPlayable` by phase. Each phase asks for the cards it plays by type: the Action phase
     for Actions, the Night phase (`Turn.nightPhase`) for Night cards, so a Night card that isn't
     an Action is never offered by day. Werewolf, both, will be offered in both as it is.
     `Game.hasNightPhase` is worked out once, from every card in the game.
   - No new specs: Raider's "a copy of a card you have in play" and Imp's "an Action you don't
     have a copy of in play" (Shop's) are `where` specs in the cards. Round 2 can make the second
     a shared one for Conclave.
   - Exorcist's Spirit piles are its `inGamesUsingThis` list: the tops of those piles are the
     options, checked against `ofType(SPIRIT) costing lessThan(...)`. Imp's pile is one
     `PileOutsideSupply` value, so Devil's Workshop and Exorcist together set it up once.
   - The client needed no new prompt or autoplay: the Night question is a play question like the
     Action phase's, and its "Enter plays them all" is for Treasures only. It got a Night color
     and the new types in its type order. Protocol 29 adds the "night" phase.
   - The Balanced bot buys up to two of each Night card costing $3 or more, the first Raider
     over Gold, and trashes with Exorcist only when it has junk. It plays Devil's Workshop first
     and Monastery last, and Monastery only with junk to trash and something gained. Big Money
     buys none.
2. **Actions that need little, and two setup rules.** Conclave, Tragic Hero, Faithful Hound,
   Changeling, and Necromancer with the Zombies (Apprentice, Mason, Spy). New:
   - "An Action card you don't have a copy of in play" (Conclave, Imp) becomes a `CardSpec`
     beside the in-play queries. So does Raider's "a copy of a card you have in play", if
     round 1 hasn't added it already.
   - Faithful Hound is `WhenDiscardThis`, which already skips Clean-up. It's set aside and comes
     into your hand at the end of the turn, which may be another player's turn.
   - Changeling's "in games using this" is a game rule, as Tax's is. For every player, "when you
     gain a card costing $3 or more" lets them exchange the gained card for a Changeling, if it's
     still where it was gained. The gain still happened (Changeling: "you did gain the card").
   - Necromancer: the Zombies go into the trash at setup (a `GameRule.Setup`). "Turn it face
     down for the turn" is a turn extension listing the cards, not a move. Necromancer's choice
     skips those cards and Durations, and plays the card with `playLeavingIt`.

   **Done.** As built:
   - The spec is `PlayerScope.actionWithNoCopyInPlay`, which Shop and Imp use now too. Raider's
     stays in Raider: it's about the attacker's play area, and no other card has it yet.
   - Changeling's rule is a `GameRule.GlobalAbilities` with `whenGains`, which are mandatory, so
     its "you may" is a yes or no inside, of a new purpose, `EXCHANGE` (protocol 30), that a bot
     can judge without reading the prompt. The client words it with the server's prompt
     ("Exchange Silver for a Changeling?"). The bots never exchange, and don't buy Changeling.
   - Necromancer's face-down cards are `Necromancer.FaceDown`, a turn extension. Its `shown()`
     goes to clients in the table's shared notes, which now have this turn's extensions after the
     game's (so War Chest's names reach the client too).
   - The Zombies are created in the trash by Necromancer's `GameRule.Setup`, and are listed with
     the cards outside the Supply (`NOCTURNE_NON_SUPPLY`) for the encyclopedia.
3. **Heirlooms whose Kingdom cards need no Boons or Hexes.** Shepherd with Pasture, Secret Cave
   with Magic Lamp (and the Wish pile), Pooka with Cursed Gold, and Cemetery with Haunted
   Mirror. New:
   - `CardType.HEIRLOOM`, and a Kingdom card's `heirloom`. For each such card in the kingdom,
     every starting deck has its Heirloom instead of a Copper. That goes in the starting deck
     `Game` already works out for Shelters. Heirlooms have no pile: returning one to "its pile"
     does nothing, as with a Shelter.
   - Pasture is Treasure–Victory and scores like Gardens. Magic Lamp needs "cards you have
     exactly one copy of in play". Haunted Mirror is a `whenTrashed`.
   - Secret Cave stays in play only if you discarded 3. That already follows from whether an
     ability was set up.
   - Wish returns itself to its pile, and gains a card to your hand only if it did.

   **Done.** As built:
   - No `heirloom` property: "Heirloom: Pasture" is a game rule, `GameRule.Heirloom(Pasture)`, in
     the Kingdom card's `inGamesUsingThis`. So it comes into the game as every other rule does,
     from an extra pile too (Secret Cave as Young Witch's Bane), and the game takes a Copper out of
     each starting deck for each one. The same list brings the pile its Heirloom gains from:
     Secret Cave the Wishes, Cemetery the Ghosts.
   - The Heirlooms are listed with the cards outside the Supply (`HEIRLOOMS`, in
     `NOCTURNE_NON_SUPPLY`) for the encyclopedia, as the Shelters are with Dark Ages'.
   - Magic Lamp counts with `groupingBy`, in the card: no other card needs "exactly one copy in
     play" yet.
   - Nothing new in the protocol: the questions are ones it has. The client got the new type in
     its type order.
   - The bots play Cursed Gold only when its $3 buys a card they want more than the rest of their
     money does, and the Balanced bot buys Cemetery near the end, as a cheaper Duchy.
4. **Boons.** The Boon deck, the 12 Boons, and the Fate cards that need nothing else: Bard,
   Blessed Village, Druid, Pixie with Goat, Tracker with Pouch, Sacred Grove, and Idol. New:
   - `Boon`, a definition like `Event`: a name and an ability, run in a `BoonScope` (a
     `PlayerScope`). Boons aren't `CardDef`s, so nothing that moves or counts cards can reach
     them. Unlike an Event, though, a Boon moves: each one is in exactly one place at a time.
     That place is the Boon deck (shuffled from the game's `Random`, and reshuffled from the
     discard pile when it runs out), the Boon discard pile, set aside by Druid, or in front of a
     player. A Boon is in front of a player after it's taken and until it's received, or until
     Clean-up if it says to keep it. Blessed Village keeps it there into the next turn, and Fool
     has three there at once. So there's a small model of places for Boons (and Hexes) of its
     own, beside the zones for cards, and each move is logged and sent.
   - The Fate type brings the Boon deck into the game (and so the Will-o'-Wisp pile, for The
     Swamp's Gift). Druid sets the top 3 aside at setup and receives them without moving them.
   - The three "keep this until Clean-up" Boons are discarded in the first Clean-up that comes,
     even if it's another player's. The River's Gift's card is drawn at the end of that turn
     (`TurnEnding`), after the Clean-up draw.
   - Blessed Village keeps its Boon for the start of your next turn. Fool (round 5) receives 3
     in an order the player picks. Pixie receives the Boon it discarded, twice. Sacred Grove
     lets the other players receive the same Boon unless it gives +$1.
   - Idol is a Treasure–Attack, so Moat can react when it's played. That should already work,
     since reactions look at the card's types, but needs a test.
   - In the protocol and the view: the Boons in the game (welcome), the size of the Boon deck,
     the face-up discard pile, Druid's Boons, and the Boons each player has taken. New events:
     Boon taken, received and discarded. The encyclopedia gets Boons as a kind of their own.
   - The bots: the Boons' choices (The Earth's Gift, The Sky's Gift, The Moon's Gift, The Sun's
     Gift), Druid's pick, and whether Pixie trashes itself.

   **Done.** As built:
   - `Boon` is in `game/Boons.kt`, with `BoonScope` and `BoonPlaces`, the Boons' places, which
     `Game.boons` holds in a game with a `GameRule.BoonDeck` (null otherwise). The Boons
     themselves are in `Nocturne.kt`, after the cards. A Boon received with nothing kept goes
     straight to the discard pile; one taken first (`takeBoon`) waits in front of its player for
     `receive` and `finishWith`, which keeps it until Clean-up or discards it.
   - One Boon can be received by several players at once (Sacred Grove): it stays in front of
     the player who took it, and is discarded once, by them.
   - The Fate type brings `Boons` and `WillOWisp.Pile` through `RULES_BY_TYPE`, as Looters bring
     Ruins.
   - Druid receives with `receive` alone, never taking the Boon, so it's never in front of anyone
     and a "keep" Boon isn't kept.
   - The River's Gift's draw is an `AtEndOfTurn` ability for the receiver, whoever's turn it is,
     so it works for another player via Sacred Grove.
   - Protocol 32: `boons` in the welcome, `PlayerView.boons` (`BoonsInfo`), `PlayerInfo.boons`,
     and four events (taken, received, discarded, shuffled). Druid's choice is an option of a
     Boon, with an `OptionKey` of kind "boon". The client words the events, without a line for
     the discard of a Boon it already named.
   - `BoonPlaces.stack` arranges the deck for tests.
5. **Hexes and States.** The Hex deck, the 12 Hexes, the 5 States, and the Doom cards: Cursed
   Village, Leprechaun, Skulk, Tormentor, Vampire with Bat, and Werewolf; also Fool with Lucky
   Coin, which needs the State Lost in the Woods. New:
   - `Hex`, like `Boon`, with its own deck and discard pile, and in front of the player who took
     it while it's being received. "Each other player receives the next Hex" takes one Hex for
     all the other players, even when every one of them is protected, and discards it after
     (*Boons and Hexes*). Receiving it is part of an Attack: Moat and Guardian block it. A Hex
     received for other reasons (Cursed Village's when-gain) is not an Attack.
   - The Doom type brings the Hex deck and the Deluded/Envious and Miserable/Twice Miserable
     States into the game. Fool brings Lost in the Woods.
   - `State`: card-shaped too, and in one place at a time: the common pool, or held by a
     player. Lost in the Woods moves from player to player. A player's States are kept in a
     player extension, with abilities worked
     out from who holds what, as the pile tokens' abilities are. Miserable and Twice Miserable
     score −2 and −4 VP, through the scoring scope. Deluded, at the start of your Buy phase,
     returns itself and bans buying Actions for the turn; `CardBuyingBan` becomes a ban on
     the cards it allows. Envious makes Silver and Gold produce $1 for the turn, which needs a
     new modifier on what a Treasure produces. Lost in the Woods is taken from whoever has it.
   - Werewolf checks the phase, as Crown does: in the Night phase it gives the Hex; otherwise
     +3 Cards. Either way it's an Attack, so Moat can be revealed both times. Vampire and Bat
     exchange for each other with `exchange`.
   - Locusts needs "cheaper, sharing a type with it". Tormentor needs "no other cards in play".
   - In the protocol and the view: the Hexes and States in the game, who holds which State and
     which side is up, and the Hex deck and discard pile. Events for receiving Hexes and for
     taking, flipping and returning States. The client shows a player's States in their status.
   - The bots: the Hexes' choices (Haunting, Fear, Bad Omens, Poverty), whether to use Lost in
     the Woods, and buying Doom cards with their cost to the other players in mind.

   **Done.** As built, it differs from the plan in a few places:
   - The Boon deck's places became a generic `CardShapedDeck<T>`, with `BoonPlaces` and
     `HexPlaces` its two kinds; `Hex` and `HexScope` are in `Boons.kt` beside `Boon`, not a file
     of their own. Hexes are never kept, so a Hex is in front of a player only while it's received.
   - "Each other player receives the next Hex" is `othersReceiveNextHex()`, the same for Skulk,
     Tormentor, Vampire and Werewolf: it takes the Hex, has the Attack's victims receive it
     (`attack { … }`, so Moat and Lighthouse work as for any Attack), and discards it. Cursed
     Village and Leprechaun use `receiveHex()`, which isn't an Attack.
   - States are `object`s in `Nocturne.kt`, held in a field of `Player`, `states` (at first a player extension, but the engine itself uses it, so it isn't one); a two-sided
     one is two States, swapped by `flipState`. Their abilities are worked out from who holds
     what (`State.whileHeld`), as planned, added to `Game.abilitiesInEffect` after the pile tokens'.
     The States a game has come in as `GameRule.IncludeStates`: Doom brings Deluded, Envious, Miserable and
     Twice Miserable, and Fool Lost in the Woods.
   - Deluded's ban is `CardBuyingBan`, now with a `CardSpec` (`AnyCard` for Mission). Envious uses
     the existing `CoinValueChange` (Coppersmith's), set up for the turn by `PlayerScope.thisTurn(name)`,
     which sets up abilities for something that isn't a play. Lost in the Woods uses a new
     `AtStartOfEachTurnOf`, a rule's or State's start-of-turn ability.
   - Miserable's VP are a `ScoreSource` of a new kind, `STATE`.
   - Locusts' and Tormentor's needs were met by what's there: a `CardSpec.where` for "shares a type
     with it", and `inPlay.all { it == card }`. Werewolf asks `isYourTurn(Phase.NIGHT)`.
   - Protocol 33: the Hexes and States in the welcome, `PlayerView.hexes` (`HexesInfo`), each
     player's `states` and `hexes`, and seven events (Hex taken, received, discarded, shuffled;
     State taken, flipped, returned). The encyclopedia has `hexes` and `states` arrays; Envious and
     Twice Miserable, missing from the wiki's list, have their text written in by hand.
   - The bots needed nothing new: their general rules answer the Hexes' questions and Lost in the
     Woods' discard, Fool's order goes by the Boon scores Druid uses, and Night cards (Vampire) are
     bought by the Night card rule.

Decided before round 1:
- Only games with a Night card have a Night phase, as the rules say.
- Boons, Hexes and States are not `Card`s. They're card-shaped things with places of their own,
  which they move between (see rounds 4 and 5), but nothing that handles cards can reach them.
- The 12 Boons, the 12 Hexes and the States themselves go in cards/Nocturne.kt, beside the cards
  that use them. The engine for them goes in game/, as Events' engine is in game/Event.kt and
  the Events themselves are in Adventures.kt: `Boon`, `Hex`, their scopes, their decks and places
  in game/Boons.kt, and `State` in game/States.kt. That split isn't needed for imports: Kotlin
  lets files and packages in one module refer to each other in a cycle, as `game` and `cards`
  already do.

## Renaissance

Planned. The set has had no new edition, only errata, so it goes in one file, cards/Renaissance.kt,
with the cards as they read now. The errata that change what a card does:
- Lantern (2019): it now works on any Border Guard played, not only your own.
- Citadel: its 2021 erratum (play the card twice) was undone in 2022: it replays the card afterwards.
- Patron (2022): its +1 Coffers comes only in an Action phase, which may be another player's.
- Exploration (2022): it counts every card gained in the Buy phase, not only the ones bought.
- Innovation (2022): it works on any Action you gain on your turn, but only once per turn.
- Scepter (2024): it's a Command card, and replays only non-Command cards.

The set has 25 Kingdom cards, 20 Projects and 5 Artifacts (Flag, Horn, Key, Lantern, Treasure
Chest). Most of what's new is engine:
- **Villagers.** A token like Coffers, spent for +1 Action at any time in your Action phase.
- **Artifacts.** Each one is unique and card-shaped, and its ability works for whoever has it.
  It's taken from whoever has it, as Lost in the Woods is.
- **Projects.** They're landscapes bought as Events are. Buying one puts one of your two cubes on
  it, and its ability then works for you for the rest of the game.
- **New timings.** "When you would shuffle" (Star Chart), "when this is revealed" (Patron),
  "cards you'd discard from play this turn" (Improve), and a round of turns after the game ends
  (Fleet).

The rounds below are ordered by what each needs, starting with Villagers, since a third of the
set uses them. Every round extends the protocol, the Python client, the encyclopedia (text from
`resources/cards.html` by `tools/import_card_text.py`, then edited by hand), the phrasebook, the
prompt samples, `CORNER_CASES.md` and the bots for what it adds, as the Nocturne rounds did. The
recommended kingdoms that use Renaissance start to pass `RecommendedKingdomsTest` once their cards
are all in.

1. **Villagers, and the cards that need only Coffers and Villagers.** Acting Troupe, Lackeys,
   Ducat, Spices, Silk Merchant, Recruiter, Sculptor, Villain. New:
   - `Player.villagers`, a field like `coffers`, with `plusVillagers` and
     `GameEvent.VillagersTaken`. Spending them is an `Instead` answer like `SpendCoffers`
     (`Answer.SpendVillagers`), at any question on your own turn while it's your Action phase.
     Each one gives +1 Action at once (`GameEvent.VillagersSpent`). Under Possession, the
     possessing player spends the possessed player's Villagers (Possession 8), as with Coffers.
   - "When you gain or trash this" (Silk Merchant; Flag Bearer later) is the existing
     `whenGained` and `whenTrashed`, written as two abilities.
   - Villain's "a card costing $2 or more" is a `CostLimit` spec. Recruiter's Villagers come
     from the trashed card's $ only (`.coins`).
   - Protocol: each player's `villagers` in the view, the reply `spendVillagers`, and the two
     events. The Python client gets `villagers N` (alone for all of them) and shows them in the
     status.
   - Bots spend a Villager when they're out of Actions with an Action in hand worth playing.
     Acting Troupe and Lackeys count as villages for how many terminals a deck can hold.

   **Done.** As built, it differs from the plan in a few places:
   - The Action phase goes on while the player has Villagers they could spend for an Action
     (`Turn.actionPhase`), not only while they have Actions. An Action chosen with none left
     spends one Villager first, so players and bots never need to spend them by hand there. The
     prompt says so ("Play an Action card, spending a Villager"), and the Python client shows it
     in its warning color (`costs_a_villager`). After Snowy Village a Villager gives nothing
     (Snowy Village 3), so the phase stops with the Actions.
   - `villagersSpendableBy` is all of the player's Villagers in their own Action phase, and none
     otherwise, as `coffersSpendableBy` is for Coffers. A Villager spent is +1 Action through
     `giveBonus`, so `BonusChange`s apply to it as to any +Action.
   - "Costing $2 or more" is a new qualifier, `atLeast` (`CostFloor`), comparing $ only.
   - Protocol 45: the question's `villagers`, each player's `villagers` in the view, the reply
     `spendVillagers`, and the events `villagersTaken` and `villagersSpent`. The client's
     command is `villager` (or `villagers`), alone for one, as `coffers` is.
   - The bots needed nothing to spend Villagers: they play what they're offered. Only Acting
     Troupe is a village to them; Lackeys gives its Villagers once, when gained, so it's a
     terminal. The balanced bot buys Spices as a Silver with more; Ducat and Lackeys cost $2,
     and like any card under $3 it doesn't buy them.
2. **Cards that need little else.** Scholar, Seer, Hideout, Mountain Village, Old Witch,
   Experiment, Priest, Inventor, Patron. **Done**, as planned; the notes below are as built. New:
   - Experiment's "unless gained with Experiment" is Port's `gainWithoutItsWhenGain`. It's
     returned to its pile after its instructions, as Encampment is, and the lose-track rule
     covers a throne-room playing it.
   - Priest: "for the rest of this turn, when you trash a card, +$2", a `whenTrashes` set up by
     the play for the turn. It adds up when played more than once, and it doesn't count the card
     the play itself trashes, since that trash happens before the ability is set up.
   - Inventor's cost reduction is Bridge's, for the turn, and adds up the same way.
   - Patron: "when something causes you to reveal this" needs a reveal that other cards can
     respond to. Every reveal goes through one primitive (`PlayerScope.reveal`, and the reveal of
     a Reaction such as Moat), which records `GameEvent.Revealed` and now also opens a window for
     a new occurrence, `CardsRevealed`. Patron answers it while any player's Action phase is on
     (2022), once for each Patron revealed. The bots need nothing new for this.

   As built, a few things the plan didn't say:
   - The reveal functions (`reveal`, `revealHand`, `revealFromDeck`, `revealNextFromDeck`,
     `digFor`) are `suspend` now, since a window can ask questions. Every caller already was.
   - Patron answers only for its owner's reveal of it: a reveal of another player's card, were
     anything to do one, gives nobody Coffers.
   - Experiment returns itself as Spoils does, straight away, not at the start of Clean-up as
     Encampment does: "return this to its pile" is one of its instructions.
   - A response window for a reveal says so to clients as the occasion `cardsRevealed`, a new
     value of a string, which an older client shows like any other; so no new protocol.
   - Bots: Experiment, Hideout, Mountain Village, Seer and Patron (whose Villager pays back its
     Action) are non-terminals; Hideout and Mountain Village villages. Hideout and Priest play
     only with junk to trash, as other cards that must trash do (`MUST_TRASH`).
3. **Abilities set up for later.** Cargo Ship, Research, Improve, Scepter. **Done**; as built, below. New:
   - Cargo Ship is a Duration only while it holds a card. Its "once this turn, when you gain a
     card, you may set it aside" is a once-only `whenGains` for the turn (Charm's `nextTimeOnly`).
     If it sets a card aside, an `atStartOfNextTurn` puts the card into your hand, and the card
     stays in play until then, as with Secret Cave. If it doesn't, Cargo Ship is discarded in
     Clean-up.
   - Research sets aside face down as many cards as the trashed card costs in $, one zone per
     play (Archive's `newFaceDownZone`). It stays in play only if it set some aside.
   - Improve: "at the start of Clean-up, you may trash an Action you would discard from play
     this turn". This needs a query for the cards in play that Clean-up will discard: those no
     ability still to come is holding (the rule Clean-up already uses). Improve can't choose
     Durations that are staying or a Cargo Ship that holds a card. It can choose itself, and a
     Cargo Ship that holds nothing. That Cargo Ship's ability can still set aside the card Improve
     gains, and then the card stays set aside for the rest of the game, since its Cargo Ship is
     gone (Cargo Ship's card reference). Improve's gain is "costing exactly $1 more".
   - Scepter: the choice between +$2 and replaying a non-Command Action you played this turn
     that's still in play. The replay is `playLeavingIt`, and the bots pick the most valuable
     Action. Scepter is a Treasure, so it never replays itself. A Duration it replays keeps
     Scepter in play as long as the Duration stays, as with Royal Carriage (*Play a card multiple
     times*).

   As built, where it differs from the above:
   - Cargo Ship works as Archive does: its play makes its zone and sets up its next-turn ability
     at once, with a new `atStartOfNextTurnIfAnyIn(zone)`, which lasts while the zone holds cards
     (`Lifetime.WhileAnyIn`). So it's a later ability of the play from the start, which a
     throne-room stays in play with, and the zone's being empty at Clean-up is what lets it go.
     Its once-only gain ability ends itself when it sets a card aside (`endThisAbility`), not
     when it's first set off, since a declined gain leaves it for the next.
   - Improve's "an Action you would discard from play" is `PlayerScope.wouldDiscardFromPlay`,
     what Clean-up's own `keptInPlay` leaves out.
   - Scepter's "played this turn and still in play" is `Turn.playedAndStillInPlay`: the turn's
     play log keeps each play's handle now, which says whether the card has left play since.
     With nothing to replay, Scepter gives +$2 without asking. The replay is `playAsThroneRoom`
     with `firstIsReplay`, as Royal Carriage's is.
   - Bots: Research is a non-terminal that plays only with junk to trash (`MUST_TRASH`); a card
     gained with Cargo Ship in play is set aside if it's worth drawing; Scepter replays an Action
     costing $4 or more, and is bought as a Silver.
4. **Artifacts.** Flag Bearer with Flag, Treasurer with Key, Swashbuckler with Treasure Chest,
   and Border Guard with Lantern and Horn. **Done**; as built, below. New:
   - `Artifact`, card-shaped beside `State` (in `CardShaped` and a new `game/Artifacts.kt`), with
     a `whileHeld` ability as States have. Each one is held by at most one player, so where they
     are is a map on `Game` from Artifact to player. `PlayerScope.takeArtifact` moves it, from
     whoever had it, and records `GameEvent.ArtifactTaken`. Their abilities are worked out from
     who holds what, added to `Game.abilitiesInEffect` after the States'. The cards bring them as
     a `GameRule.IncludeArtifact` each (Border Guard has two), as Fool brings Lost in the Woods.
   - Flag: "when drawing your hand, +1 Card" is `CleanUpExtraDraw` (Expedition's), for the
     holder. Key: +$1 at the start of the holder's turns (`AtStartOfEachTurnOf`). Treasure Chest:
     gain a Copper at the start of the holder's Buy phase (`BuyPhaseStarting`).
   - Horn: "once per turn, when you discard a Border Guard from play, you may put it onto your
     deck". This is a `WhenDiscardThisFromPlay`-style response that works in Clean-up too, used
     up for the turn once it's used.
   - Lantern (2019): when any Border Guard is played by the player who has Lantern, it reveals 3
     and discards 2, and all 3 must be Actions for the holder to take Horn or Lantern. Border
     Guard's code asks `has(Lantern)` for the counts, which is simpler than a "when you would
     resolve" mechanism. That mechanism would be needed only if something else could change the
     counts. Under Possession, the player who has Lantern is the possessed player.
   - Treasurer gains a Treasure from the trash to your hand. Swashbuckler's "if your discard pile
     has any cards in it" is checked after the draw.
   - Protocol: the Artifacts in the welcome, as the States are, each player's `artifacts` in the
     view, and the `artifactTaken` event. The encyclopedia gets an `artifacts` array. The client
     shows a player's Artifacts in their status.
   - Bots: Treasurer takes the Key when it has no Treasure worth trashing and none worth taking
     from the trash. Border Guard takes Lantern first, then Horn.

   As built, where it differs from the above:
   - Who has each Artifact is a private map on `Game` (`holderOf`, `artifactsOf`), changed only by
     `PlayerScope.takeArtifact`, which records `GameEvent.ArtifactTaken` with whom it came from.
   - Horn is Herbalist's `whenDiscards` (from play, moving the card), kept for the holder; its
     "once per turn" is the turn's `usedThisTurn` (see Innovation, round 6) rather than
     `endThisAbility`, since an Artifact's abilities are worked out again each time, so there's no
     one ability to end.
   - Treasure Chest is `atStartOfEachBuyPhase`, as Arena's ability is, and Flag the
     `drawExtraInCleanUp` that Expedition uses.
   - Protocol 46: the welcome's `artifacts`, each player's `artifacts` in the view, and the
     `artifactTaken` event. The client shows them in a tan, in the status and the `cards` table.
   - Bots: Border Guard is a non-terminal. Treasurer gains a Treasure better than Copper from
     the trash first, then trashes a junk Treasure, and otherwise takes the Key.
5. **Projects.** Buying them, and the Projects whose abilities use timings the engine has:
   Cathedral, City Gate, Pageant, Exploration, Fair, Silos, Sinister Plot, Academy, Guildhall,
   Piazza, Barracks, Crop Rotation, Road Network, Sewers, Canal. New:
   - `Project` (game/Project.kt), a `Landscape` beside `Event` and `Landmark`: a name, a cost, and
     the abilities it gives its owners (`forOwners`, worked out like a State's). Each player has
     at most 2 cubes and can't buy the same Project twice: `Game.canBuy(player, project)`.
     `Game.projectCubes` records who has a cube on each Project, and buying one records
     `GameEvent.ProjectBought` and takes a Buy and $, as an Event does. Cubes are never removed.
   - The buy question's `BuyChoice` and `Purchase` get a third kind, `OfProject`, and the remote
     `Ask.Buy` gets `OfferedProject`s.
   - Setup: Projects are dealt in with the Events and Landmarks (at most 2 landscapes in all).
     They get a limit of their own (`--projects`, a `CountRange` like `--events`), `--sets`
     brings Renaissance's, and `--cards` takes Project names.
   - Sinister Plot keeps a count of tokens for each player on it, as a game extension.
   - Canal is a `CostChange` of −$1 during its owners' turns. Sewers is a `whenTrashes` that
     skips trashes it caused itself (its own trash). Road Network is a `whenGains` on other
     players' Victory gains.
   - Pageant, at the end of your Buy phase, offers $1 for +1 Coffers. Exploration (2022), at
     the end of your Buy phase, gives +1 Coffers and +1 Villager if you gained no cards in that
     Buy phase (`gainedBy(player, inPhase)`).
   - Protocol: the Projects in the welcome, the cubes in the view (`projectCubes`), and the
     `projectBought` event. The client lists the Projects after the Landmarks, with each one's
     owners.
   - Bots: the balanced bot buys a Project only with nothing better to buy. It favours the ones
     that pay off every turn (Barracks, Fair, Academy with Actions, Guildhall with Treasures) and
     takes Cathedral or Sewers only while it has junk. Big Money buys none.

   As built, where it differs from the above:
   - Who has a cube on each Project is a private map on `Game` (`ownersOf`, `projectsOf`), changed
     only by `placeCube`, which buying calls (`Turn.buyProject`). `Abilities` works out each owner's
     `forOwners` abilities every time, as it does a State's.
   - Protocol 47: each player's `projects` in the view, as their Artifacts are, rather than a
     `projectCubes` map: the client lists each Project's owners from them. Also the welcome's and
     the hub's game summary's `projects`, the buy question's `OfferedProject`s, a `buy` reply's
     `project`, and the `projectBought` event. The client numbers the Projects after the Events,
     shows them in a pink under "PROJECTS" in the buy question, and has `--projects` in its menu.
   - Pageant and Exploration use a new timing, `atEndOfEachBuyPhase` (`AtEndOfEachBuyPhase`), the
     lasting kind of `atEndOfBuyPhase`. Pageant pays with `PlayerScope.payCoins`, and isn't asked
     with no $ left.
   - Canal is `if (isYourTurn()) reduceCosts(1)`: a Project's abilities are worked out afresh each
     time, so the reduction is there only during its owner's turns, and the "In effect" list shows it
     only then. `isYourTurn()` is false with no turn being played (the final decks are sorted by
     cost after the game). Projects' and Events' costs never change.
   - Sinister Plot's tokens are a player extension (`SinisterPlot.Tokens`), shown in their status.
   - Sewers skips the trash of each card it's trashing right now (`Sewers.Trashing`, a game
     extension): only that card, so a trash its trashing sets off does set Sewers off again.
   - The deal with limits draws the number of Events first, then of Landmarks, and the Projects
     get the rest. With no Projects in the pool, no Landmark number is drawn, so seeds deal as they
     did. Random games now have Projects in the pool, though, so a seed of an old game without
     limits deals differently; saved games keep their setup text, so they're unaffected.
   - Start-of-turn abilities from different Projects (Fair and Barracks) ask which goes first, as
     any two different abilities in a window do, though the order of these can't matter.
   - Bots: the buy rules are asked about Projects before the card they'd buy, and told which it is
     (`projectToBuy(..., instead)`): the balanced bot buys a Project instead of a Silver or Gold
     while the game is far from its end, if it costs about as much, and with nothing else worth
     buying, any it wants (Pageant and City Gate only then). It takes its Sinister Plot tokens off
     once there are 2.
6. **Projects that change the engine.** Citadel, Innovation, Star Chart, Capitalism, Fleet. New:
   - Citadel (2021): "the first time you play an Action card during each of your turns, play it
     again afterwards". This is a `PlayBonus`-like before-play check that turns the play into a
     throne-room play of the card, so the lose-track rule is the same as Throne Room's.
   - Innovation (2022): "once per turn, when you gain an Action card on your turn, you may set it
     aside, and if you do, play it". This is a `whenGains` that is used up for the turn once it's
     used, and plays the card from where it was set aside.
   - Star Chart: "when you shuffle, you may pick one of the cards to go on top". `Game`'s
     shuffling gets a hook: before a shuffle of the discard pile into the deck, the player is
     asked (through the decider, from `Game.draw`) for a card to keep aside, and that card goes
     on top after the shuffle. Inn's and other shuffles go through the same hook. Avoid and Order
     of Astrologers can use it later.
   - Capitalism: "during your turns, Action cards with +$ amounts in their text are also
     Treasures". `Game.typesOf` already changes an Estate's types by whose turn it is. Capitalism
     adds Treasure for Action cards marked `plusCoinsInText`, a new `CardDef` property set by
     hand. A test checks the property against the encyclopedia text (`+{$`). Such a card is
     played in the Buy phase as Crown is, and the Python client's Enter doesn't play them
     (`treasures` plays only the basic Treasures).
   - Fleet: "after the game ends, there's an extra round of turns just for players with this".
     When the game would end, if anyone has a cube on Fleet and no Fleet round has been played,
     the game plays one turn each, in turn order from the next player, for each owner, and then
     ends whatever the piles say. `Game.isOver` gets a phase for this. The view says so.
   - The bots don't buy Capitalism or Star Chart. They buy Citadel and Innovation as they buy
     villages, and Fleet only late.

   As built, where it differs from the above:
   - Citadel is as it reads now (2022): an `afterPlays` that replays the card (`Play.replay()`), with
     the same handle, so a card that has moved is replayed where it is, as Throne Room's second play
     would be. Which play is the first of the turn is its place in the turn's record of plays
     (`Play.isFirstPlayThisTurn`): a replay is a later play, as are the cards a play plays.
   - Innovation's "once per turn", like Horn's, is the turn's `usedThisTurn`, a set of the
     card-shaped things used this turn, added to before the card is played. One use a turn in all is
     enough: only the turn's player can use Innovation, and only one player has Horn. A Project's or
     an Artifact's abilities are worked out afresh, so `endThisAbility` can't end them, and keying
     uses by the ability's identity would lean on it more than it can bear. Once-per-turn Events
     stay with `eventsBought`, which "once per game" looks back through.
   - Star Chart is a triggered ability in a window of its own, `Occurrence.Shuffling`, not a hook in
     `Game.draw`: with others like it (Avoid, Order of Astrologers) the player orders them, and under
     Possession it's the shuffler who's asked. The window has a `Shuffle`, whose `putOnTopAfter` says
     which card goes on top. The rest is all inside the deck, so it's seen only as `Shuffled`'s
     `keptOnTop`, a count.
   - So a shuffle can ask a question, and everything that can shuffle is now `suspend`: `Game.draw`,
     `moveFromDeck` and the others that take from the deck, and the `PlayerScope` helpers that use
     them (`plusCards`, and the bonuses, which a Sinister Plot draw or a +1 Card token can go
     through). The starting hands are dealt without `draw`, as there's no discard pile to shuffle.
   - Capitalism isn't a `CardDef` property: its list of cards is its own (`Capitalism.CHANGED`), and
     a test checks it against the encyclopedia. Its ability is a modifier, `TypeAdded`, which
     `Game.typesOf` reads; the client already shows the types a card has now (`typesNow`).
   - Fleet is a modifier, `TurnAfterGameEnds`. When the end conditions are first met after a turn,
     the game starts the extra round (`Game.extraRound`, recorded as `ExtraRoundStarted`), whose
     members are fixed then, and plays their turns with `TurnStarted.inExtraRound`; `isOver` is true
     once the round is done. Extra turns are taken as usual in between, but none after the round's
     last turn. `winnersOf` leaves the round's turns out of the tie-breaker.
   - Protocol 48: `turnStarted`'s `extraRound`, the `extraRoundStarted` event and `shuffled`'s
     `keptOnTop`. The client says each in the log.
   - With the set complete, the Recommended Kingdoms with Renaissance are playable.

Decided before round 1:
- Villagers and Coffers are counts on `Player`, not extensions: the engine itself spends them.
- Artifacts are card-shaped, like States, and never `Card`s. Projects are landscapes, like
  Events.
- Lantern and Horn are checked in Border Guard's own code (`has(Lantern)`, a Horn ability on
  discard), not by a general "when you would resolve" mechanism. That mechanism is for when a
  second card needs it.

## Promos

Promo cards, sold on their own, are a set of their own, `cards/Promos.kt` (`PROMOS`), each as it reads
now. They're in random kingdoms as any expansion's cards are (`CURRENT_KINGDOM_CARDS`), `--sets promos`
deals from them, and the encyclopedia has them as "Promos". Governor and Prince so far.
- Governor is three options of the engine's usual kinds; its "remodel" is Upgrade's
  `trashFromHand(AnyCard, GainLimit(+n, exact = true), optional = true)` for each player in turn.
- Prince is Archive's shape: a face-up zone set aside "with Prince", and
  `atStartOfEachTurnWhileAnyIn(zone) { playLeavingIt(...) }`, which keeps it in play while the card
  is there. The engine's lose-track rules give the rest: the card can't move itself, and a Throne
  Room played leaving it gives a Duration's replay this turn only.

## Exact setup and recommended kingdoms

`--setup Card:Choice` and `--exact` (settings `setup` and `exact`) make a game with nothing left
to chance, for playing a recommended kingdom. What setup chooses at random, and can be named
instead: Young Witch's Bane and Ferryman's pile (`ExtraKingdomPile`, named in `chooseExtraPiles`),
Obelisk's pile (`SupplyPileChoice`, `Game.pileChosenFor`) and Druid's 3 Boons (`BoonsSetAside`,
`Game.boonsChosenFor`: named one at a time, up to 3). Each is a `GameRule` the card brings, so
`--exact` finds the ones it needs from the cards: it asks for the 10 cards and each of those
choices named (`unchosenSupplyPiles`, `unchosenBoons`), and uses no random numbers for the
kingdom. Naming a choice brings its card into the game (`SetupChoices.implied`).

`client/recommended-kingdoms.txt` has the wiki's recommended kingdoms, in plain text for players (it's in the
download), each as the line that creates a game of it at a server's menu (`new -x -c ...`; the same options
work after `play`), made by `tools/recommended_kingdoms.py` from the wiki's pages (saved in
`resources/recommended`), kingdoms with cards the engine doesn't have yet listed apart at the
end. `RecommendedKingdomsTest` sets each up. Where the wiki doesn't say (Obelisk's pile), the
first Action pile of the kingdom is used. Only the current editions' kingdoms are listed: those with a 1st edition set, or a card a 2nd edition removed, are left out. The wiki's Farrier for Ferryman
is its own mistake, so that one is listed as refused, and tested to be.
