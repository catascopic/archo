# Rules corner cases

Odd rules interactions to keep in mind: the ones the engine already gets right (so a change
doesn't quietly break them), and the ones we expect to meet as more cards arrive.

The rules reference is `../resources/Dominion_CompleteRules_v11.1.txt`, the text export of the
Complete Rules PDF. Section names below are its headings; "Minion 3" means note 3 in the card
reference entry for Minion.

For plans and design work, see [IDEAS.md](IDEAS.md).

## Handled

Each has a test; the test name is given where it isn't obvious.

### Losing track (Stop-Moving rule)
*Rules: Advanced timing rules: The "lose track" rule.*

- **Throne Room + Feast** trashes Feast once but gains twice: "gain a card" doesn't depend on
  the trashing.
- **Throne Room + Mining Village** gives +1 Card +2 Actions twice, but +$2 only once. The second
  play doesn't even ask (`Play.canMoveThis`).
- **A throne-room can replay a card it has lost track of** (2021 errata). Feast and Mining Village
  are played the second time from the trash.
- **Covering the top card of a deck** loses track of it; **covering a card in a discard pile
  doesn't** (2019 errata). **Shuffling** loses track. **Moving a card away and back** still loses
  track. (`TrackingTest`)
- **Putting a card into the middle or bottom of a deck** covers nothing (Secret Passage).

### Moving cards
- **Revealed or looked-at cards are set aside**, not left on the deck, and aren't included if
  you have to shuffle partway through. *Rules: Revealing or looking at cards.* (Library, Patrol,
  Sentry, Bandit)
- **Masquerade's passing isn't gaining.** Everyone chooses before any card moves, players with
  empty hands are skipped, and the card's owner changes with its zone. *Masquerade.*
- **Discarding goes to the discard pile of whoever has the card now**, not who started with it.

### Reactions and timing
*Rules: Reaction cards: Resolving reactions and timing.*

- **Reactions happen when the Attack is played, before it does anything**, so other players
  react before Minion's player chooses an option, and Moat works against Replace even though
  it only sometimes attacks. *Minion 3.*
- **A Moat drawn by Diplomat can be revealed to the same Attack.** (`ReactionTest`)
- **The same Diplomat can be revealed again** while the hand is still 5 or more; Secret Chamber
  any number of times.
- **When a later player reacts, earlier players get another chance.**
- **Moat isn't offered again once you're protected**: revealing it would change nothing. This
  also keeps the window from asking forever.
- **Watchtower reacts to gains on anyone's turn** (a Curse from Witch), **a Watchtower gained to
  your hand can react to its own gain**, and **a second Watchtower isn't offered** once the first
  has moved the card. *Watchtower.* (`PreviewTest`)
- **A gained card is tracked from where it was gained to.** If Watchtower moves it, Replace has
  lost track and can't put it on your deck; `gain` returns a `Tracked` taken at the moment of the
  gain. *Replace; Move gained card.* **Ironworks** still gives its bonuses for a card Watchtower
  trashed: our reading of *Not optional "if you do"*, which says a card trashed by Watchtower was
  still gained. The Ironworks entry doesn't say so directly.

### Choices and "if you do"
*Rules: Resolving effects: Effects contingent on other effects.*

- **Pawn and Courtier**: choose all options first, then do them in the order the card lists them.
- **Mill** with 1 card in hand: you may discard it, but get no $. **Trading Post** with 1 card:
  trash it, no Silver. ("Do X for Y" works like "if you do".)
- **Torturer**: a victim may pick an option they can't carry out.
- **Replace gaining a Farm**: goes onto your deck *and* gives out Curses. **Ironworks gaining a
  Farm**: +$1 and +1 Card.
- **Remodel / Upgrade** with nothing to trash: no gain.

### Counting and values
- **Conspirator counts plays, not cards**: Throne Room + Conspirator is three plays, and a
  trashed Mining Village still counts. *Conspirator.*
- **Merchant and Coppersmith only affect Treasures played after them.** Throne Room + Merchant
  gives +$2 on the first Silver.
- **Bridge is cumulative** (Throne Room + Bridge is -$2), and **costs never go below $0**.

## Expected

Not handled yet. Each will need care when the cards that cause it arrive.

### Triggers
*Rules: Advanced timing rules: More concurrent abilities can trigger; Common effects: Triggered
ability. Design notes: IDEAS.md, "Trigger windows".*

- **A card that enters play while something is being resolved can trigger on it.** Gain a
  Livery or Duplicate and play it with Innovation: it triggers on its own gain. Gain-and-play a
  Goons on when-buy: it triggers on that buy. Border Village gaining a Cargo Ship played via
  Innovation: the Border Village can go on the Cargo Ship.
- **One-time triggers resolve once per occurrence**; Reactions in hand can be used again.
- **Mandatory triggers** must all resolve before a window closes; their owner picks the order.
  When several players have triggers, go in turn order.
- **Triggers use the facts of the actual occurrence** (Livery checks the cost when the card was
  gained), but **"when X, if Y" checks Y when resolving** (Basilica, Wine Merchant…).
- **Merchant played during a Silver's after-play abilities** should still trigger on that Silver.
  `Turn.afterEachPlay` currently runs over a snapshot of its hooks, so it wouldn't.
- **If resolving one ability triggers another, the new one resolves first**, before the first
  continues (Graverobber trashing a Cultist: draw from Cultist, then Graverobber gains).

### Gaining, trashing, discarding
- **Several trashes or discards from one effect happen at once** (Chapel, Sentry, and Militia
  since 2022); when-trash / when-discard abilities resolve afterwards. We move cards one at a time.
- **Several gains from one effect happen one by one**, with when-gain abilities after each.
- **Cards gained to your hand or deck go there directly**, before any when-gain abilities.
- **Watchtower and Inn on the same gain** (or Border Village, Changeling): the player chooses the
  order of when-gain abilities, and whichever moves the card makes the others lose track.
  *Lose track rule, examples 1, 3 and 4.* Only Watchtower exists so far, so there's no order to choose.

### Playing cards in odd ways
- **Band of Misfits, Overlord, Captain** play a card while leaving it in the Supply. *Common
  effects: Play a card while leaving it.* It isn't in play, so "trash this" fails.
- **Durations stay in play** until their last effect, and so does the throne-room that played
  them. Since 2025, a Duration removed from play stops its later effects.
- **Prince** sets the card aside and plays it each turn.

### Costs and values
- **Costs are clamped to $0 once, after all changes apply.** Revisit if anything raises a cost
  after a reduction.
- **Changes that outlast a turn** (Highway while in play, Envious until your next turn) need a
  modifier registry with lifetimes; today's only last the turn.
- **A card whose cost changes after it's gained** (Fisherman, Destrier) still triggers by its
  cost at the time of the gain.

### Information
- **Secret Passage's position is public**, but the game log doesn't show it.
- **Passed cards (Masquerade) are seen only by the two players involved.** The log handles this;
  future clients must too.
