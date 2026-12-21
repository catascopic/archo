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
- **Treasures are played in the player's order, and they may stop with some in hand.** The
  Buy phase asks again after each answer until the player plays none or has none left, so
  under Corsair a player can lead with a Silver and keep their Gold. *Rules: Buy phase.*
  (`SeasideTest`)
- **Throne Room + Treasure Map gains Golds once**, even with more Treasure Maps in hand: the
  second play can't trash itself, so it didn't trash "those two". *Treasure Map.* (`SeasideTest`)
- **Island played again by Throne Room, or from the Supply by Band of Misfits**, can't move
  itself but still puts a card from the hand on the mat. *Island.*
- **Throne Room + Embargo** gives +$4 but one token: the second play can't trash itself, and the
  token needs "if you did" (2019 version). *Embargo.* (`SeasideFirstEditionTest`)

### Moving cards
- **Revealed or looked-at cards are set aside**, not left on the deck, and aren't included if
  you have to shuffle partway through. *Rules: Revealing or looking at cards.* (Library, Patrol,
  Sentry, Bandit). That includes a single card looked at while you decide: Crystal Ball's top
  card, put back if you don't play, trash or discard it, and Pearl Diver's bottom card, which
  goes on top or back on the bottom. *Crystal Ball.* (`ProsperityTreasuresTest`,
  `SeasideFirstEditionTest`)
- **Revealing your hand reveals it even when it's empty** (Bureaucrat, Cutpurse, Shanty Town):
  what it shows is what isn't there. The log says "reveals an empty hand". (`SeasideTest`)
- **Masquerade's passing isn't gaining.** Everyone chooses before any card moves, players with
  empty hands are skipped, and the card's owner changes with its zone. *Masquerade.*
- **Discarding goes to the discard pile of whoever has the card now**, not who started with it.
- **Lookout with fewer than 3 cards** does what it can, in order: with 2, trash one and discard
  the other; with 1, trash it. *Lookout.*
- **Cards on mats are still yours**: Island's (and the card it took) score, and so do Native
  Village's face-down cards.
- **Returning a card to the Supply puts it on top of the pile it belongs to**, even an empty
  one (Ambassador). Returning none still gives the others a copy; one who revealed Moat gets
  none. *Ambassador.*
- **Looking at the bottom of an empty deck shuffles first**, as drawing would; with one card in
  the deck, the bottom card is the top, so there's nothing to ask (Pearl Diver). Everyone sees
  the bottom card taken and where it goes; only its owner sees which card it is.
- **Digging reveals one card at a time** (`PlayerScope.digFor`: Adventurer, Saboteur), so it
  shuffles only when the deck runs out, without the cards already revealed; with deck and
  discard pile both empty it stops with what it found. *Dig for cards; Adventurer.* (`BaseSetFirstEditionTest`)
- **Spy is "each player", starting with you**: you reveal your own top card first, and a Moat
  only keeps the others out of it. The Spy's player decides each card. *Each player; Spy.*
- **Thief's victims trash, then the thief gains, then the victims discard**: after everyone has
  revealed and trashed, the thief gains any of the trashed cards still in the trash, one at a
  time in the order they choose, and only then do the victims discard the rest of what they
  revealed. A victim with no Treasures revealed trashes nothing. *Thief.*
- **Sea Hag's victims discard their top card even with no Curses left**, and an empty deck still
  gets the Curse. Ghost Ship's victims choose what goes back, and in what order.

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
  has moved the card. *Watchtower.* (`ProsperityTest`)
- **A gained card is tracked from where it was gained to.** If Watchtower moves it, Replace has
  lost track and can't put it on your deck; `gain` returns a `Tracked` taken at the moment of the
  gain. *Replace; Move gained card.* **Ironworks** still gives its bonuses for a card Watchtower
  trashed: it was gained (*Not optional "if you do"*), and its types are checked where it is
  now (*Inherited Estate*: a gained Estate that Watchtower trashed "will just be a Victory card
  when its types are checked").
- **When-buy comes between buying and gaining**: an Embargo token's Curse is gained before the
  bought card, so buying the last Curse from an Embargoed Curse pile gains it from the token and
  the buy gains nothing. Gaining from an Embargoed pile without buying gives no Curse.
  *Embargo.* Each token is its own when-buy ability (since 2017): several resolve without
  asking, and with another when-buy ability (Talisman) the buyer picks the order.
  *Embargo; Gain on when-buy.* (`ProsperityBuyingTest`) A token added to another pile while
  the buy's abilities resolve doesn't make the bought pile's token trigger again: each token's
  ability is known by its pile, not by its place among all the tokens.
  (`SeasideFirstEditionTest`)
- **Talisman** goes by what the bought card cost when bought (Bridge can bring a $5 card down to
  it), copies only non-Victory cards, and only on buying; its copy is gained first, so it can
  take the pile's last card and leave the buy nothing. Each Talisman in play gains one; order
  between copies isn't asked. *Talisman; Gain on when-buy.*
- **Trade Route**: setup puts a token on every Victory Supply pile, Action–Victory ones (Great
  Hall) included. A split pile's type is its Randomizer's, whatever card is on top (Knights,
  with Dame Josephine on top, get none). *Rules § IV, "Pile type and cost".* (`SplitPileTest`) The first gain from a pile, by anyone, moves its token to the mat, once; it's a
  triggered ability of the gain, so it happens even if Watchtower trashes the card first, and the
  gainer orders it with their others. Trashing a card from the pile (Lurker) doesn't move it, nor
  does gaining one from the trash. Trade Route trashes first, then counts the tokens, and gives
  +1 Buy and the $ even with nothing to trash. *Trade Route.* (`TradeRouteTest`)
- **Goons** gives +1 VP per buy for each Goons *in play*: Throne Room + Goons is one. Gaining
  without buying gives nothing. *Goons.*
- **Hoard** (2022) gains a Gold only for the gain a buy led to: not a Victory card gained another
  way, nor a copy Talisman gained. Once triggered it resolves even if Watchtower trashed the
  bought card. *Hoard.* (`ProsperityBuyingTest`)
- **Several when-gain abilities on one gain: the player picks the order**, and whichever moves
  the card makes the others lose track. Royal Seal first means Watchtower isn't offered.
  **Border Village + Watchtower, gained onto the deck**: resolve Border Village first, put the
  Smithy it gains onto the deck with Watchtower, and the Border Village is covered, so Watchtower
  can't move it any more. *Lose track rule, example 4.*
- **Mandatory triggers must resolve before the window closes** (Border Village's gain), even if
  the card has been trashed meanwhile; **one-time triggers resolve once per occurrence**, while
  Reactions in hand can be revealed again. *Watchtower 1; Move gained card.*
- **A triggered ability resolves even if what let it trigger changes first.** Gain a Mint with
  Royal Seal in play and resolve Mint's ability first: it trashes the Royal Seal, whose ability
  still resolves and can put the Mint onto your deck. *Mint 5; Resolve all triggered abilities.*
  (`ProsperityTest`)
- **Royal Seal's "may" is a question inside its ability, not a choice to use it**: as a
  triggered ability it always resolves, then asks. With two in play, once one has put the card
  onto the deck the other has nothing left to do and isn't asked; declining one leaves the card
  where it is, so the other asks too. *Royal Seal; Triggered ability.* (`ProsperityTest`)
- **It resolves to the extent possible, so one with nothing left to do isn't offered.** Once
  Watchtower has trashed the gained card, Royal Seal isn't asked; once it has trashed a gained
  Duration, Sailor isn't asked, and its "once this turn" is kept for the next Duration. A
  Reaction in hand is only offered while it's there: Pirate played from your hand needs to be
  in it still (no card can take it out mid-window yet, so that has no test).
- **A gain inside a window opens its own window**, which finishes before the outer one carries on
  (the card Border Village gains can be top-decked by Watchtower).
- **Clerk can be played from your hand at the start of your turn**, using no Action. It's a
  Reaction that plays itself, but only on your turn. Each Clerk is its own offer, so several can
  be played, before or after Durations, and you may keep them. Played this way it's still an
  Attack: Moat blocks it. *Clerk.* (`ProsperityActionsTest`)

### Choices and "if you do"
*Rules: Resolving effects: Effects contingent on other effects.*

- **Putting cards onto the deck in any order** asks nothing when there's no order to choose: one
  card, or cards that are all the same card (copies can't be told apart). `BaseSetTest` (Sentry).
- **Pawn and Courtier**: choose all options first, then do them in the order the card lists them.
- **Mill** with 1 card in hand: you may discard it, but get no $. It is one decision (discard 2,
  or none: `optional` on a card choice), and with an empty hand nothing is asked. **Trading Post** with 1 card:
  trash it, no Silver. ("Do X for Y" works like "if you do".)
- **Torturer**: a victim may pick an option they can't carry out.
- **Replace gaining a Farm**: goes onto your deck *and* gives out Curses. **Ironworks gaining a
  Farm**: +$1 and +1 Card.
- **Remodel / Upgrade** with nothing to trash: no gain.
- **Anvil**: "discard a Treasure to gain" is "if you do", so declining (or having no Treasure)
  gains nothing. **Vault**: another player may discard their only card but draws nothing; it
  isn't an Attack, so Moat isn't offered. *Do X to.* (`ProsperityActionsTest`)
- **Cellar** as printed now gives "+1 Card per card discarded", a +Cards bonus, so changes to
  +Cards (Way of the Chameleon) change it. Some 2016–18 printings said "draw that many" instead,
  which they wouldn't. *Way of the Chameleon 4.* (`BaseSetTest`)
- **Forge** totals the trashed cards' costs as they are once trashed (Bridge lowers them), and
  must gain a card costing exactly that: trashing nothing gains a $0 card; if nothing costs the
  total, nothing is gained. *Forge.*
- **Investment**: you trash a card from your hand first (if you have one), and choose an option
  even with nothing to trash. Its VP come only from trashing itself, so played twice (Tiara) it
  trashes two cards from hand but pays VP once; the hand is revealed after the first trash, and
  two Coppers count as one name. *Investment; Do X to.* (`ProsperityVpTest`)
- **Mountebank**: a victim who doesn't discard a Curse gains a Curse, then a Copper, each even
  if the other pile is empty. *Mountebank.* (`ProsperityVpTest`)

- **Naming a card**: any card may be named, even one not in the game. *Name a card.*
  **War Chest**: the player to your left names; you gain a card costing up to $5 that wasn't
  named for any War Chest this turn (the names add up), and it makes no $. The named cards can
  still be bought or gained other ways, and next turn starts afresh. *War Chest.*
  **Contraband**: you can't buy the named card this turn, and it isn't offered; you can still
  gain it other ways, and other players can buy it. *Contraband.* (`ProsperityNamingTest`)

### Trashing and discarding
*Rules: Basic timing rules: When-trash abilities, When-discard abilities; Clean-up phase.*
(`WhenTrashAndDiscardTest`, with Tunnel and stand-ins for Fortress, Market Square and Alchemist,
since none of our other cards has these abilities yet; Tunnel's own cases in `HinterlandsTest`)

- **Several cards trashed or discarded by one effect move at once** (Chapel, Sentry, Steward,
  Trading Post; Militia since 2022, Cellar), and only then do their when-trash or when-discard
  abilities resolve, in one window, in the order the player chooses. So when Militia makes you
  discard a Tunnel and a Watchtower, the Watchtower has left your hand before Tunnel's Gold is
  gained. *Tunnel.*
- **Every way of trashing or discarding sets those abilities off**: from the hand, a card
  trashing itself (Feast), from the deck (Swindler, Sea Hag), a gained card (Watchtower), and
  Clean-up.
- **The player told to trash a card is the one who trashes it**, even when it's another player's
  Attack (Swindler's victim).
- **Trashing from the Supply is trashing**, but the card wasn't anyone's: Lurker trashing a
  Fortress puts it into your hand (without gaining it), and Market Square isn't set off.
  *Fortress; Market Square.*
- **Clean-up discards cards in play one at a time**, each with its own window, and then the hand
  all at once. Tunnel ("other than during Clean-up") isn't set off then. *Clean-up phase.*
- **Gaining a card to your discard pile isn't discarding it.** *When you discard this.*
- **Chancellor puts the deck into the discard pile; it doesn't discard it** (an erratum to the
  rulebook's wording), so a Tunnel in the deck gives no Gold. It's done without looking through
  the deck, and with an empty deck there's nothing to ask. *Chancellor.*
- **Tunnel can only be discarded because something else says so**, so it's usually on another
  player's turn, and from wherever that discards it: the hand (Militia), the deck (Sea Hag), or
  cards an Attack revealed (Bandit). **Each Tunnel discarded at once may gain a Gold**, and
  revealing it is optional. **Revealing it for some other reason gains nothing** (Bureaucrat).
  *Tunnel; When you discard this.* (`HinterlandsTest`)
- **Mint trashes Treasures whenever it's gained** (2022), bought or not, on anyone's turn: the
  gainer's Treasures in play, all at once, except Durations (Astrolabe). The $ they made is
  kept, so the rest of the Buy phase can spend it. It happens even if Watchtower trashed the
  Mint first: it was gained all the same. *Mint; Removed from play.* (`ProsperityTest`)

### Playing a card while leaving it
*Rules: Common effects: Play a card while leaving it; Band of Misfits.* (`BandOfMisfitsTest`)

- **Band of Misfits plays a card from the Supply without moving it.** The card never enters play,
  so it's lost track of from the start: Feast can't trash itself (but still gains), Mining Village
  doesn't offer to, and Clean-up doesn't discard it.
- **It's still a play**: it counts for Conspirator, and others can react to an Attack played this way.
- **Other abilities can still move it**: Workshop played this way can gain that very Workshop.
- **Commands can't play Commands**, so Band of Misfits can't play itself or loop. Since 2025 it
  can't play Durations either. Throne Room + Band of Misfits chooses a card for each play.

### Durations
*Rules: Duration cards: Setting up later abilities; Playing a Duration card multiple times;
Later abilities stopping.* (`DurationTest`, with Caravan)

- **A Duration stays in play through Clean-up** while it has an ability to come, and is discarded
  in the Clean-up of the turn the ability happens.
- **A throne-room that played a Duration stays in play with it**, but only the one that played
  it directly: Throne Room + Throne Room + Caravan + Smithy keeps the second Throne Room. King's
  Court too, and **King's Court + King's Court plays three cards, three times each**. *Play a
  card multiple times.* (`ProsperityActionsTest`)
- **Since 2025, a Duration's later ability stops if its play lost track of it** (moved out of
  play), and a throne-room's replay stops if the throne-room did. So Band of Misfits playing a
  Throne Room on Caravan draws just 1 card next turn, and Band of Misfits can't play Durations.
- **Ongoing abilities last from the play until your next turn starts** (Lighthouse), ending
  before any start-of-turn abilities, so they don't cover that turn. They work on anyone's turn.
  If the Duration leaves play, they last only until the end of the current turn. Lighthouse
  protects before anyone reacts, so Moat isn't offered. *Ongoing ability until your next turn;
  Lighthouse.*
- **An ongoing ability that triggers is resolved by whoever does what it says**, every time it's
  set off, without being used up: Monkey's owner draws when the player to their right gains a
  card (on anyone's turn, even from the owner's own Witch); Corsair's victim trashes their Silver.
  Throne Room + Monkey draws 2 per gain. *Ongoing ability until your next turn; Monkey.*
- **Corsair takes the first Silver or Gold played in each turn, after it makes its $**, counting
  plays from before Corsair: if one was already played that turn, nothing goes. Two Corsairs
  still take one card (the second lost track of it). Who's affected is settled when it's played,
  so Moat or an earlier Lighthouse protects for the whole time; an extra turn loses a card too.
  *Corsair.*
- **Blockade's ability lasts while the gained card is set aside**, not until the next turn
  starts, so it can outlast other start-of-turn abilities. It works only on the gaining player's
  own turn, and they resolve the Curse. Two Blockades on one card give two Curses. If Watchtower
  moves the gained card, both abilities stop at once and Blockade is discarded that turn.
  Blockading a Curse makes the next Curse gained on another's turn take the whole pile, since
  each Curse gained sets it off again. *Blockade.*
- **A Reaction that plays itself (Pirate) can be played on anyone's turn**, to any player's
  Treasure gain, using no Action. It goes into its owner's play area, and a Duration waits there
  through that turn's Clean-up until its owner's turn. Its +Actions, +Buys and +$ would do
  nothing on someone else's turn; +Cards would draw. Several Pirates can react to one gain.
  "This turn" counts are per player: Bob's Pirate isn't one of Alice's plays (Conspirator), and
  Corsair's "first Silver" counts only the victim's own plays. *Reaction that plays itself;
  Effects when it's not your turn; Pirate.*
- **Sailor plays one gained Duration, once that turn**: wherever it was gained to, in any phase
  (a Treasure–Duration in the Action phase too). Declining keeps the offer for a later
  Duration. Throne Room + Sailor plays two, but not one twice: the first play moves it, so the
  second has lost track (and isn't offered). If Sailor's later ability is stopped, playing a
  gained Duration still works that turn. *Sailor.*
- **"On this turn and your next turn" (Bridge Troll's cost change) isn't "until your next
  turn"**: it doesn't apply on other players' turns in between. It's a this-turn change now,
  and another set up by the later ability, so if the play loses track of the card, only this
  turn's happens. A this-turn change ends with its turn even if nothing runs Clean-up.
  *Bridge Troll.* (with a stand-in, since there's no −$1 token yet)
- **Several start-of-turn abilities: the player picks the order**, except when they're all from one
  card (Throne Room + Caravan), where it can't matter.
- **Treasury checks the Buy phase only** (2022 wording): a Victory card gained in the Action
  phase doesn't stop it. With two Buy phases (Villa), it checks each at its end: see Villa. Its ability happens at the end of the Buy phase whether or not it's still
  in play; then it can't move, and isn't offered. Throne Room + Treasury asks once: the second
  ability finds it already moved. Two Treasuries resolve without asking their order, since
  neither is a Duration and order can't change anything. *Treasury.*
- **A Duration that sets nothing up is discarded the same turn** (Haven or Tactician with an
  empty hand). So Throne Room + Tactician gives its bonus once: the second play has nothing to
  discard. *Failing to set up later abilities; Tactician.*
- **Cards a Duration sets aside are still yours but not in play** (they count for scoring), and
  Haven's are face down: only their owner sees them. **If its ability is stopped, they stay set
  aside for the rest of the game**: with Band of Misfits → Throne Room → Haven, only the
  replay's card. *Durations that set aside cards.*
- **What the start of a turn brings in can still answer it**, since its window looks again after
  each ability: a Clerk that Den of Sin draws can be played; a Hireling that Ghost plays draws
  this turn already, once for each play; a Ratcatcher that Ghost plays can be called. But a
  Duration that Ghost plays (Caravan) waits for the next turn: "at the start of your next turn"
  isn't this one. *Advanced timing rules: More concurrent abilities can trigger; Play a card at
  the start of your turn.* (`NocturneTest`)

### Extra turns
*Rules: Outpost; Abilities between turns; Game end; Clean-up phase.* (`OutpostTest`)

- **Outpost sets up two abilities**: Clean-up this turn draws 3, which always happens; and an
  extra turn after this one, which is a later ability and stops if Outpost left play (2025 rule).
- **"Not a third turn in a row" is checked between turns, not when Outpost is played.** Two
  Outposts, or Throne Room + Outpost, give one extra turn, and so does an Outpost played on the
  extra turn. The one that gives no turn stays in play until the next Clean-up, which is usually
  the next player's; Throne Room + Outpost keeps both there.
- **That limit is Outpost's own, not a game rule** (2023 errata to six cards). An extra turn
  with no limit (Seize the Day) taken *after* Outpost's gives three turns in a row; taken first,
  it makes Outpost's the third, so Outpost's doesn't happen. *Seize the Day.* An extra turn from
  a card that isn't a Duration (Possession) doesn't keep the card in play, and nothing stops it.
- **Clean-up discards every player's cards in play** that nothing keeps there, not just the turn
  player's.
- **No extra turn once the game has ended**: the game ends at the end of a turn, before anything
  between turns. That includes one that had already triggered: with two extra turns to come, if
  the game ends during the first, the second doesn't happen.
- **The extra turn is your next turn**: Caravan's start-of-turn ability happens then.

### Counting and values
- **Conspirator counts plays, not cards**: Throne Room + Conspirator is three plays, and a
  trashed Mining Village still counts. *Conspirator.*
- **Merchant and Coppersmith only affect Treasures played after them.** Throne Room + Merchant
  gives +$2 on the first Silver.
- **Bridge is cumulative** (Throne Room + Bridge is -$2), and **costs never go below $0**.
- **City counts the empty Supply piles as it's played**: one or more gives +1 Card, two or more
  also +1 Buy and +$1. Piles that empty later don't change it. *City.* (`ProsperityActionsTest`)
- **Pirate Ship's +$ is counted when it's chosen**: Throne Room + Pirate Ship can raid, then
  take +$1 for the token it just added. A raid adds one token however many players trashed a
  Treasure, and the player of Pirate Ship chooses which Treasure each victim trashes.
  *Pirate Ship.*
- **Smugglers looks at the right-hand player's last turn**, at every card they gained in it, not
  just bought, and at what those cards cost now (two Bridges let it take a Province). Cards
  they gained on your turn don't count, and if they've had no turn there's nothing to take.
  *Smugglers.*
- **With Charlatan in the kingdom, every Curse is a Treasure too**, for the whole game and
  wherever it is: it's played in the Buy phase for $1, Mine can trash it from hand, Bandit
  trashes it when revealed, gaining Mint trashes it from play, and Courtier gives two choices
  for it. It's still worth -1 VP. Without Charlatan, none of that. Charlatan's +$3 comes even
  when no Curses are left. *Charlatan.* (`CharlatanTest`, `ProsperityTest`)
- **Bank counts the Treasures in play as it's played**, counting itself, so it's best played
  last; a Bank played twice (Tiara) counts each time, and with Charlatan, Curses count.
  **Quarry's cost change is this turn's and cumulative** (Tiara + Quarry: Actions cost $4 less),
  only for Actions, and never below $0. *Bank; Quarry.* (`ProsperityTreasuresTest`)
- **Bishop** gives +$1 and +1 VP even with nothing to trash, then +1 VP per $2 of the trashed
  card's cost, rounded down, as it costs once trashed (after Bridge, Gold gives 2, not 3). The
  others may trash a card but get no VP, and it isn't an Attack. *Bishop.* (`ProsperityVpTest`)
- **Collection's +1 VP is for each Action you gain this turn**, bought or not; each Collection
  played (or each play of one, with Tiara) adds another. Other players' gains don't count.
  *Collection.* (`ProsperityVpTest`)
- **VP tokens** are kept per player and added to the score at the end. *Victory point tokens.*
- **Counting House takes only cards named Copper**: with Charlatan, Curses are Treasures but
  not Coppers. *Counting House.* (`ProsperityVpTest`)

- **Games with Colonies** have 12 Platinum and 8 Colonies with two players, 12 with more, and
  end when either the Province or the Colony pile is empty (or three piles, as usual). Whether
  to use them is random, by whether one kingdom card picked at random is from Prosperity (1st
  edition cards count); a kingdom with no Prosperity cards never has them, and deciding that
  uses no random numbers, so such kingdoms keep their seeds. `--colonies` and `--no-colonies`
  override it. *Setup: Colonies; End of the game.* (`ColonyTest`)

- **Peddler's cost drops only in a Buy phase**: $2 less per Action card the player whose Buy
  phase it is has in play (not other players'), for everyone, never below $0; at other times
  it's $8, whatever is in play. Other reductions add to it (Bridge). *Peddler.*
- **Grand Market can't be bought with a Copper in play**, only your own Coppers count, and it
  isn't offered to buy then. It can still be gained other ways, and a Copper that left play
  (Mint trashed it) no longer counts. *Grand Market.* (`ProsperityCostsTest`)

### Treasures that do things
- **An Action played in the Buy phase** (Crystal Ball) uses no Action, and Treasures it draws
  can still be played. *Actions in your Buy phase; Play an Action card.* Crystal Ball offers to
  play the card only if it's an Action or a Treasure.
- **Tiara plays a Treasure twice as a throne-room does**: with a Duration Treasure (Astrolabe)
  it stays in play too, and Merchant gives +$1 only for the first play of the Silver. Its "gains
  may go onto your deck" comes first, so it also covers what that Treasure gains. Several of
  those abilities (Tiara + Tiara) each ask about a gain until one has moved the card.
  *Tiara; Play a card multiple times.* (`ProsperityTreasuresTest`)
- **Venture and Loan dig for a Treasure** (one card at a time; no Treasure, nothing to play) and
  deal with the others in the card's order: Venture discards them first, so a discarded
  Tunnel's Gold comes before the Treasure is played; Loan trashes or discards the Treasure first.
  *Venture; Loan; "Dig for" cards.* (`ProsperityTreasuresTest`)

### Potion costs (Alchemy)
*Rules: Card costs; Potions; Swindler; Saboteur; Talisman; Remodel.* (`AlchemyTest`)

- **A cost has two parts, compared part by part.** "Up to" is every part at most the limit's,
  "exactly" every part equal, and a lower cost is no part higher and at least one lower. So
  Golem ($4P) is neither cheaper nor dearer than Gold ($6), and a limit with no Potion ("up to
  $5": University, Workshop, War Chest; "less than" Border Village or Band of Misfits; Forge's
  "exactly") never allows a Potion card. `CostRelation.allows`.
- **"$X or more" checks only $** (Saboteur digs past Transmute), and **so does "$4 or less"**
  in reverse: it has no Potion, so Talisman doesn't copy a Potion card.
- **Cost changes touch only $** (Bridge), and **"+1 Card per $1"** (Apprentice) or "+$ equal to
  its cost" (Salvager) reads only $. Apprentice adds 2 Cards for a Potion, by its own text.
- **A remodel keeps the Potion part**: trashing Golem, Remodel can gain up to $6P, and Saboteur's
  "$2 less" is up to $2P. A fixed limit has none (Anvil). `GainLimit.specFor`.
- **"A cheaper card" isn't "$1 less"** (Stonemason, Locusts): a lower cost is no part higher and
  one lower, so trashing Golem ($4P) allows a $4 card, which "up to $3P" wouldn't.
  `GainLimit.cheaper`.
- **The same cost includes the Potion** (Swindler: Golem for Golem, never Familiar for Silver).
- **The Potion pile** (16) is in the Supply only when a kingdom card has a Potion in its cost,
  after Platinum among the basic Treasures. Herbalist (2022) and Apprentice don't.
- **Buying a Potion card spends a Potion** as well as the $. A Potion played on someone else's
  turn makes nothing to spend, like their +$.

### Alchemy's cards
*Rules: each card's Card Reference entry.* (`AlchemyTest`)

- **Transmute gains a card per type** of the trashed card, in the card's order: Mill (Action and
  Victory) gives a Duchy, then a Gold. A Curse gives nothing.
- **Vineyard counts Action cards by type**, so Action-Victory cards (Mill) count.
- **Apothecary draws first**, then reveals 4.
- **Herbalist (2022) sets up a this-turn ability**: when you discard a Treasure from play, once.
  It's asked about each Treasure as it's discarded until one goes onto the deck; played twice it
  saves two. A Duration Treasure that stays in play isn't discarded, so it can't be chosen.
- **Alchemist (2022) sets up a start-of-Clean-up ability**, so a Potion in play counts whether or
  not it was spent. Played twice, the first ability moves it and the second can't.
- **Scrying Pool's first part is for everyone, you first**, and Moat protects from it; the dig is
  only yours. A top card you put back is the first card the dig reveals. The revealed cards go
  into the hand in the order they were revealed.
- **Golem digs past Golems** for 2 Actions, discards the rest first, then plays the two in the
  order you choose, each fully before the next; the plays use no Actions. Two copies of one card
  need no choice. If only one Action turns up, it plays that one.
- **Apprentice checks the cost once the card is trashed**, so a cost reduction draws fewer.

### Possession
*Rules: Possession (current version, 2023), and its detailed timing.* (`PossessionTest`)

- **The possessed player takes the turn; the possessing player decides.** Every question to the
  possessed player goes to the controller's decider (`Game.deciderFor`). Their Attacks affect the
  possessing player as usual, who answers as themself.
- **Every gain is redirected** (`PlayerScope.controllerGains`): the possessing player gains the
  card, to their discard pile. The possessed player gains nothing, so their when-gain abilities
  don't happen and effects about "the gained card" find none: Ironworks gives no bonus.
  The log says so: a card bought on that turn reads "Bob buys Estate" and then "Alice gains it
  instead", where an ordinary buy's gain gets no line of its own.
- **Their trashed cards are set aside by an ordinary when-trash ability**, which the possessed
  player (so the possessing one) orders with their own. *Fortress 2*: set aside first, Fortress
  can't go back to the hand; Fortress first, there's nothing to set aside. (A stand-in, Boomerang.)
  They go to their discard pile at the end of the turn, after the new hand is drawn.
- **Possession's abilities work only during the possessed turn** (`Lifetime.DuringTurn`): on
  Alice's own turn, after playing it, Bob's card that her Swindler trashes stays trashed and Bob
  gains his own replacement. A second Possession's abilities, whose turn never comes, end too.
- **VP tokens go to the possessing player** (the current version: "any tokens the Possessed
  player would get", *Possession 5*), Debt too (see Debt). Coffers still stay theirs: not yet
  changed to the current version.  (`VP tokens Bob would take on the possessed turn, Alice takes`)
- **The extra turn is their next turn**: their Durations (Caravan) resolve on it. They still take
  their own turn after it.
- **Not a 2nd extra turn in a row** (2023): two Possessions, or Throne Room + Possession, give one.
  The check is between turns: `turnsInARow(taker) == 0`.
- **Bots can drive a possessed turn** (whole games, `PossessionTest`), though they play it as if
  for the possessed player (see Expected).

### Cornucopia & Guilds
*Rules: each card's Card Reference entry; Copy of a card / Differently named cards; Play a card
at the start of your turn; Not optional "if you do".* (`CornucopiaGuildsTest`)

- **Differently named means by name**: copies are cards with the same name, so "Knight" and
  "Castle" (later) will be types, not names. `oneOfEachName`, `differentlyNamedCount`.
- **Menagerie with an empty hand draws 3**: no two cards in it share a name.
- **Shop checks what's in play as you choose**, Shop included, so it never plays another Shop.
  Its play uses no Action.
- **Advisor's left-hand player picks even from fewer than 3** revealed cards; with one, it's
  discarded and nothing goes into the hand. *Get from deck, then discard.*
- **Farmhands sets aside on anyone's turn**, from the hand, possibly itself (gained to the hand
  by Artisan), and the card is played at the start of its owner's next turn, using no Action. A
  Treasure played then makes its $. Two set-aside cards are played in the order their owner
  chooses; two copies of one card need no choice. It's face up: the log names it to everyone.
- **A Duration played at the start of a turn** (by Farmhands) does its next-turn part on the turn
  after, not in the turn it's played in, though that turn is still starting. The same goes for
  any "at the start of your next turn" ability. *Play a card at the start of your turn.*
- **Remake trashes and gains one card at a time**: the first gain's when-gain abilities (Farmhands
  setting a card aside) come before the second card is chosen. Nothing costing exactly $1 more
  means no gain. *Triggered ability.*
- **Horn of Plenty counts the cards in play as it's played**, itself included, and makes no $.
  It's trashed if the card it gained is a Victory card, even if Watchtower then moved that card;
  if nothing was gained (none affordable, or Possession), it stays. Played twice (Tiara), the
  second play doesn't count it once it's trashed. *Horn of Plenty 5–6.*
- **Hunting Party reveals the hand after drawing**, then digs for a card not named like any in
  it. Finding none, it discards everything it revealed.
- **Jester**: a Victory card gives the victim a Curse; anything else, Jester's player chooses who
  gains a copy, Potion cards included. With no copy in the Supply (an empty pile, or a card
  that has none), nobody gains one and nothing is asked.
- **Journeyman** digs for 3 cards not of the named name and discards the rest; it isn't drawing.
- **Soothsayer's "if they did"**: a victim draws only if they gained a Curse. One that Watchtower
  trashes was gained; none left means none gained. The others gain Curses even with no Gold left.
- **Fairgrounds** gives 2 VP per 5 differently named cards, rounded down, itself included.

### Coffers
*Rules: Coffers and Villagers (§ IV); each card's Card Reference entry; Possession; "Do X to".*
(`CoffersTest`, `FootpadTest`, `PossessionTest`, `RemoteDeciderTest`)

- **Coffers can be spent at any question on your own turn** (2022), even in the middle of a
  card, for +$1 each; then the question is asked again, made afresh: in the Buy phase, the
  dearer cards are now offered and the prompt gives the new total.
- **Never on another player's turn, and never more than you have**: the engine refuses both.
- **Possession**: the possessing player spends the possessed player's Coffers on that turn, and
  can't spend their own. Coffers the possessed player takes stay theirs (unlike VP tokens and
  Debt, which go to the possessing player; the current Possession gives them Coffers too).
- **Plaza and Butcher are "do X for/to"**: no Treasure discarded, no Coffers; no card trashed,
  no Coffers question and no gain (Butcher's +2 Coffers stay).
- **Butcher** can spend none (gaining a card costing up to the trashed one's cost), or more than
  the 2 it gives. The Coffers it spends still give +$1 each. Coffers spent the usual way while
  its question is open don't count for its gain, and the question is asked again with what's left.
- **Baker's setup** gives every player 1 Coffers, in games with Baker.
- **Merchant Guild** counts every card gained in the Buy phase, bought or not, and gives its
  Coffers at the end of that phase, too late to spend on a buy. Played twice, it gives them twice.
  Under Possession the possessed player gains nothing, so gets nothing.
- **Footpad's rule is in every game it's in**, whether anyone has a Footpad: anyone who gains a
  card in an Action phase, on anyone's turn, draws a card, one per card gained. The start of a
  turn is in its Action phase; the Buy phase isn't. Soothsayer's victims draw twice. A card
  gained onto the deck can be the card drawn.

### Overpaying
*Rules: Overpay (§ IV); each card's Card Reference entry; Possession.*
(`OverpayTest`, `PossessionTest`)

- **How much to overpay is chosen while paying**, before the card is bought, from $0 up to all
  that's left after its cost, Potions included. Coffers can be spent at that question, and are
  why it's asked even with nothing left over. When-buy abilities that give $ come too late.
- **The overpay ability is a when-gain ability** that only a card that was bought, and overpaid
  for, has: gaining it any other way, or overpaying $0, does nothing. It can be ordered among
  the other when-gain abilities like any of them.
- **The "+" in "$2+" is ignored for costs**: Stonemason is $2.
- **Possession**: the possessed player isn't asked and gets no overpay ability (the possessing
  player gains the card, but didn't buy it).
- **Stonemason** gains 2 cards costing less than the trashed one, which can be different cards
  (a $0 card gains nothing). Overpaid, it gains 2 Action cards costing exactly the overpaid
  amount, Potion included: overpaying $0P gains Potion-cost Actions such as Transmute.
- **Herald** plays an Action on top of the deck; any other card stays there. Overpaid, it must
  put a card per $1 from the discard pile onto the deck, in any order; the Herald itself is in
  the discard pile by then and can be one. With too few, it puts all of them.
- **Farrier**'s overpay draws a card per $1 at the end of the turn, after the Clean-up hand.
- **Infirmary** plays itself once per $1 overpaid, each play finished before the next, moving it
  into play. A card that moves it first (Watchtower trashing it) stops the plays.
- **Doctor** (1st edition) names a card, trashes the revealed ones among the top 3 that match,
  and puts the rest back in any order. Overpaid, it looks at the top card once per $1, one at a
  time: a card put back is the one looked at next.
- **Masterpiece** (1st edition) gains a Silver per $1 overpaid.

### Piles of their own
*Rules: Special setup, Cornucopia (§ I); Gaining a card and Empty Supply piles (§ III); "Do X
to"; the Card Reference entries for Joust, Reward, Young Witch, Ferryman, Tournament and Prize,
and each Reward and Prize; Crown 3.*
(`PilesOutsideSupplyTest`, `JoustTest`, `YoungWitchTest`, `FerrymanTest`, `TournamentTest`)

- **A pile outside the Supply** (Rewards, Prizes, Ferryman's pile) can't be bought from, and
  only a card that says to gain from it does. Its running out isn't an empty Supply pile.
- **Rewards**: one of each in a 2-player game, two of each with more players. Prizes: one of each.
- **Extra Kingdom piles are chosen at setup**, at random from the unused cards of the right
  cost ($2 or $3 for the Bane, $3 or $4 for Ferryman's pile; no Potion). A card chosen is in the
  game, so its own setup happens: Young Witch as Ferryman's pile brings a Bane. They're chosen
  as piles, by the Randomizer's cost: with a split pile as the Bane, every card from it is a Bane
  card. *Rules § IV, "Pile type and cost".* (`SplitPileBaneTest`)
- **Setup choices can be named instead** (`--setup Card:Choice`; `--exact` requires it): a named
  Bane or Ferryman's pile must still be the right cost and not already in the game, and is kept
  out of the cards dealt at random, so a card named for the pile isn't also dealt into the kingdom.
  Naming one brings its owner into the game (a Bane brings Young Witch), but a Bane isn't one of
  the 10 kingdom cards. Farrier ($2) as Ferryman's pile is refused: the recommended kingdom that
  has it is a mistake on the wiki. (`PilesOutsideSupplyTest`, `RecommendedKingdomsTest`)
- **Obelisk's pile can be named**: any Action Supply pile of the game, Ruins and split piles
  included. If it's the Bane it needs no card of its own, as the Bane is in the Supply; a pile
  for Ferryman isn't, so that has to be in the kingdom too. (`ObeliskPileTest`)
- **Druid's 3 Boons can be named** (`Druid:TheSkysGift`, once for each), in any number up to 3, the
  rest being the top of the shuffled Boons; the same Boon can't be named twice. (`GameSettingsTest`)
- **`--exact` leaves nothing to chance**: all 10 kingdom cards named, the Bane, Ferryman's pile,
  Obelisk's pile and all 3 of Druid's Boons too; only the Events and Landmarks named are used;
  Colonies and Shelters only if said. It's refused with `--sets`, `--preview`, the counts of
  Events and Landmarks, and `--reroll`, all of which are for random cards. The deck is still
  shuffled as usual. (`GameSettingsTest`)
- **Joust** may set aside a Province ("do X to"): with no Rewards left it still can, for
  nothing. Any Reward can be taken, not just the top one, to the hand. The Province is
  discarded in Clean-up. Under Throne Room, two Provinces for two Rewards.
- **Coronet** is an Action and a Treasure in any phase: played in the Buy phase it still plays an
  Action twice, and in the Action phase a Treasure. A Reward can't be chosen.
- **Courser** and **Trusty Steed** do their two different choices in the order listed; Trusty
  Steed's deck goes into the discard pile after its Silvers, which isn't discarding.
- **Demesne** counts every Gold you have; **Housecarl** counts itself; **Huge Turnip** counts
  its own 2 Coffers; **Renown** and **Princess** (2022 version: playing it, not having it in
  play) stack when played again.
- **Young Witch**: the others reveal a Bane after you draw and discard; a Bane that's a Reaction
  (Moat) can be revealed for either reason, and revealing it is a choice. Revealed as a Reaction
  against the Attack, it protects, so there's no Bane question.
- **Ferryman**'s when-gain gains the top card of its pile, so nothing once it's empty.
- **Tournament**: every player who may reveals a Province before you choose your gain. Only you
  discard yours. You choose a Prize or a Duchy, gained onto your deck, so the +1 Card (if no one
  else revealed) draws it. **Diadem** counts Actions left, not Action cards.

### The rest of the 1st edition
*Rules: the Card Reference entries for Farming Village, Fortune Teller, Harvest, Horse Traders and
Taxman; "Dig for" cards; Differently named cards; Copy of a card; Reaction to Attack; Detailed
timing for certain cards (Horse Traders).* (`CornucopiaGuildsFirstEditionTest`)

- **Farming Village and Fortune Teller dig** one card at a time for the first card of either type
  (an Action or Treasure; a Victory card or Curse), shuffling without the cards revealed so far;
  finding none, everything revealed is discarded. Farming Village's card goes into the hand
  without being drawn (*Farming Village 2*). Fortune Teller's goes back on top, then the rest
  are discarded.
- **Harvest counts the cards it revealed**, by name, before discarding them: fewer than 4 if the
  deck and discard pile ran out.
- **Horse Traders** discards 2 cards, or the 1 left, and gives its +1 Buy and +$3 either way. **Its
  Reaction sets it aside from the hand instead of revealing it**, when another player plays an
  Attack; it isn't offered for your own. Several can be set aside for one Attack, alongside
  Moat, and one drawn by Diplomat can still react to it. At the start of the owner's next turn,
  each gives +1 Card (a +Cards bonus) and comes back to the hand: an ability no play set up, as
  Farmhands' is. Two need no choice of order.
- **Taxman** trashes first, after any Reactions; then each other player with 5 or more cards in
  hand discards a copy of it or reveals their hand to show they have none; then you gain the
  Treasure onto your deck. Trashing nothing, the others aren't touched and nothing is gained.

### Hinterlands
*Rules: each card's Card Reference entry; Get from deck, then discard; Triggered ability; Set up a
later ability; Gained to your deck; Variable production; Cost reduction.* (`HinterlandsTest`)

- **"The first time you played a Crossroads (Fool's Gold) this turn" counts plays**, this one
  included: Throne Room's second play of a Crossroads gives no +3 Actions, and Tiara's second play
  of a Fool's Gold makes $4. *Crossroads; Fool's Gold.*
- **Fool's Gold reacts to another player gaining a Province, on anyone's turn**, from the hand,
  and each copy in hand may react to the same Province; the Gold goes onto the deck. Not for your
  own Province. *Fool's Gold.*
- **Develop gains its two cards one at a time, onto the deck, in the order chosen**, so the
  second is on top. With nothing at one of the two costs (a $2 card trashed: nothing costs $1),
  only the other is gained, and the order isn't asked. *Develop.*
- **Oasis gives its bonuses with no card to discard.** *Oasis.*
- **Scheme chooses as a card is discarded from play**, in Clean-up or not; it may choose itself,
  and saves one card per play (Throne Room: two). *Scheme 2016.*
- **Jack of All Trades goes in order: gain, look and maybe discard, draw, trash.** The top card
  is set aside while looked at; it's discarded or goes back. "Draw until 5" draws (it isn't
  +Cards), and nothing with 5 in hand already. The trash is a non-Treasure, optional.
- **Spice Merchant's choice comes only if a Treasure was trashed.**
- **Cartographer's cards are set aside while looked at**, as Sentry's are. *Reveal / look at
  cards and discard.*
- **Cauldron counts every Action card you gained this turn, but only a third gain after it's
  played gives the Curses**: three gained before it, none; one before and two after, yes.
  Another player's gains don't count, and nor do non-Actions. It's an Attack: a player who
  revealed Moat when it was played gets no Curse. Played twice, twice. **Cauldron's player
  resolves it**, so each victim gains the Curse before resolving their own abilities set off by
  the same gain: Bob's Monkey can't draw him a Watchtower in time. *Cauldron.*
- **Haggler triggers on gaining a card you bought** (2022), not on buying, and only for buys
  after it's played; the cheaper card is worked out from the bought card's cost as Haggler's
  ability resolves. A card gained without buying gives nothing. *Haggler.*
- **Highway's reduction is set up by playing it** (2022), so it lasts the turn even if the
  Highway leaves play, and Throne Room doubles it. Costs stop at $0. *Highway.*
- **Inn's Actions come from the discard pile, the Inn too** if it was gained there, and the deck
  is shuffled even with none chosen. An Inn shuffled in is lost track of, so a Watchtower in hand
  isn't offered for it afterwards. *Inn.*
- **Margrave's victims draw first, then discard down to 3.** *Get from deck, then discard.*
- **Souk's −$1 per card comes off everything you have**, not just its own $7, but never below
  $0: with $3 already and 9 cards in hand, $1 is left. The log shows what it takes, "-$7".
  Its when-gain trash is optional. *Souk.*
- **Stables and Wheelwright give nothing without their discard**; Wheelwright's gain is an
  Action costing up to the discarded card's cost.
- **Witch's Hut reveals both cards before discarding them**, so whether both are Actions is
  settled then. With fewer than 2 to discard there's no "both". Moat protects. *Witch's Hut.*
- **Reactions that play themselves** (Guard Dog, Weaver, Trail, Berserker) use no Action, on
  anyone's turn. Played on another player's turn, the card stays in its owner's play area until
  that turn's Clean-up, and only its +Cards do anything (the turn's pools are that player's).
  *Reaction that plays itself; Effects when it's not your turn.*
- **Guard Dog plays from the hand when another player plays an Attack**, before the Attack does
  anything; not for your own. A Guard Dog drawn by one can be played too. It checks the hand
  size after its first +2 Cards. It doesn't protect you. *Guard Dog.*
- **Weaver and Trail play when discarded other than in Clean-up** (anyone's Clean-up), from
  where they were discarded to. Discarded down to 3 (Militia), the discarding is done all at once
  first, and Trail's card isn't discarded again. One shuffled in by another's draw is lost track
  of and can't be played. *Village Green 4–7.*
- **Trail plays when gained or trashed too**, from the trash (it was still trashed). Watchtower
  trashing a gained Trail sets off both abilities, but it's played once at most: whichever plays
  it first, the other has lost track of it. *Trail.*
- **Berserker is played when gained if you have an Action in play as its ability resolves** (an
  Action played by an earlier when-gain ability counts). It isn't optional, but once something
  else has moved it (Watchtower), it can't be. *Berserker.*
- **Nomads' +$2 when gained or trashed is outside any play**, so it isn't a play's bonus, but it's
  still a bonus (`PlayerScope.plusCoins`). Gained in your Buy phase, it can be spent. On another
  player's turn it gives nothing to anyone. Unlike Trail's, its when-trash ability works in
  Clean-up too. *Nomads; Effects when it's not your turn.*
- **Trader gains a Silver per $1 the trashed card costs after it's trashed** (Highway lowers it).
  Trashing a card is not optional. *Trader 1–2.*
- **Trader's Reaction exchanges a card you gain, on anyone's turn** (the Curse from another
  player's Witch). The card goes back to its pile from wherever it was gained to, and a Silver
  comes from the Supply to your discard pile. That isn't gaining the Silver, and the card was still
  gained. It's offered only while the gained card hasn't moved, belongs to a pile (in the Supply
  or not), and there's a Silver to take. So a second Trader isn't offered once the first has
  exchanged the card. A Trader gained to your hand can exchange itself. *Trader 4–8; Exchanging.*
- **Farmland's trash isn't optional** (when gained), and it can't gain another Farmland, even as
  the only card costing exactly $2 more. *Farmland 2022.*

#### Hinterlands 1st edition
*Rules: each card's Card Reference entry; Each player/Each other player; Gained to your deck;
Gain on when-buy; Grouping of effects.* (`HinterlandsFirstEditionTest`)

- **Embassy's Silvers and Ill-Gotten Gains' Curses go in turn order from the current player**,
  skipping the gainer, not from the gainer's left: gained on Alice's turn by Bob, Alice gets hers
  first, then Carol. (`PlayerScope.othersFromCurrentPlayer`.) *Embassy erratum; Ill-Gotten Gains
  erratum.*
- **Gaining Ill-Gotten Gains or buying Noble Brigand isn't playing an Attack**, so Moat can't be
  revealed, and Lighthouse doesn't protect either: it only works when another player plays an
  Attack card. *Ill-Gotten Gains 2; Noble Brigand 2; Lighthouse.*
- **Noble Brigand gives a Copper to a player who revealed no Treasure**, with an empty deck too,
  but not to one who revealed only Coppers. Its buyer gains the trashed cards still in the trash,
  after everyone is attacked, and before gaining the Noble Brigand. *Noble Brigand.*
- **Nomad Camp goes onto your deck when gained to your discard pile**, bought or not; a gain that
  names another place (your hand) wins. It isn't a when-gain ability, so nothing responds to it.
  *Nomad Camp.*
- **Mandarin's when-gain puts every Treasure in play onto the deck**, in the order you choose; the
  $ they made stays. *Mandarin.*
- **Duchess's looking is each player's own choice** and not an Attack. In games using it, gaining
  a Duchy offers a Duchess to whoever gained it, on anyone's turn; declining is fine. *Duchess.*
- **Oracle's choice is both cards together**, made by Oracle's player for everyone; their owner
  orders cards put back. Then you draw 2, which may be the cards you put back. Moat protects the
  others; you always reveal yours. *Oracle.*
- **Silk Road counts every Victory card you have, Silk Roads included.** *Silk Road.*

#### Dark Ages
*Rules: each card's Card Reference entry; Dig for; Discard, then get from deck; Differently named
cards; Variable production; Name a card; Triggered ability.* (`DarkAgesTest`)

- **The "trash a card from your hand" cards still do the rest with nothing to trash**: Altar
  gains, Forager counts the trash, Junk Dealer gives its bonuses. Altar trashes before it gains.
  *Altar; Forager; Junk Dealer.*
- **Forager counts differently named Treasures in the trash after trashing**, so the card it just
  trashed counts; Curses and Victory cards don't. *Forager.*
- **Ironmonger's bonuses come from the revealed card whether it's discarded or put back**, one per
  type (Mill, an Action–Victory card, gives +1 Action and +1 Card). Put back, a Victory card is
  the card its +1 Card draws. *Ironmonger.*
- **Poor House's -$1 per Treasure can take $ made before it**, but never below $0. *Poor House.*
- **Count's first choice happens as far as it can**: "discard 2" with one card in hand discards
  it, and the second choice still comes. *Count.*
- **Rebuild can name any card**, and skips only cards with that name. It discards the other
  revealed cards before trashing the Victory card it found, then gains one costing up to $3 more;
  finding none, it discards everything. *Rebuild.*
- **Scavenger's putting the deck into the discard pile isn't discarding** (no "when you discard
  this"), isn't asked with an empty deck, and the card put back from the discard pile is then the
  whole deck. Putting a card back isn't optional. *Scavenger.*
- **Storeroom draws as many as it discarded** (drawing, not +Cards), then discards again for $;
  zero is fine both times. *Storeroom.*
- **Vagrant takes Curses, Ruins, Shelters and Victory cards**, a card with any of those types
  included. *Vagrant.*
- **Wandering Minstrel's Actions go back in the order you choose**; the rest are discarded.
  *Wandering Minstrel.*
- **Beggar's Reaction doesn't protect**: discarding it for an Attack gains 2 Silvers (the first
  onto the deck), and the Attack still hits. It's discarded, not revealed. *Beggar.*
- **Market Square reacts to any of its owner's cards being trashed, on anyone's turn** (Swindler
  trashing Bob's top card), and not to anyone else's. Each Market Square in hand can be discarded
  for the same trashed card. *Market Square 1–3.*
- **Fortress trashed goes back to the hand**, but was still trashed (Altar still gains). *Fortress.*
- **Rats' pile has 20 cards.** With only Rats in hand it reveals them; trashing two Rats at once
  draws a card for each, one ability at a time. *Rats; Special setup.*
- **Procession and Counterfeit can't play Durations** (2019 and 2022 versions). They trash the
  card through the play's own handle, so a card that left play when played (Feast) isn't trashed
  again; Procession still gains, by the played card's cost. Played on a Throne Room that plays a
  Duration, Procession trashes the Throne Room, so its replay's ability next turn doesn't happen.
  *Procession 3–4; Counterfeit 1, 4.*
- **Rogue gains from the trash if it can, and only otherwise attacks**: each other player trashes
  one of their 2 revealed cards costing from $3 to $6, their own choice. It's an Attack when played
  either way. "From $3 to $6" leaves out costs with a Potion. *Rogue; Graverobber.*
- **Graverobber's remodel gains a card of any type**; the trash gain goes onto the deck, and gains
  nothing if no card in the trash costs from $3 to $6. *Graverobber.*
- **The when-trash gains** (Catacombs: a cheaper card; Feodum: 3 Silvers; Hunting Grounds: a Duchy
  or 3 Estates; Squire: an Attack card) are the trasher's, like every when-trash ability.
- **A card that names what it gains can take it from a pile outside the Supply** (2019 erratum):
  Bandit Camp's and Pillage's Spoils, Urchin's Mercenary. A card gained by its cost alone can't.
  *Rules § III, "Gaining a card".*
- **Spoils and Madman return themselves to their pile, unless they've left play**: played twice
  (Counterfeit on Spoils, Throne Room on Madman), the second return fails, so Spoils makes $3 both
  times, and Madman draws only once (but gives +2 Actions both times). Counterfeit can't trash the
  returned Spoils either. *Spoils; Madman; Counterfeit 1.*
- **Mercenary does the rest only if it trashed 2 cards**: with one card in hand it may trash that
  one, for nothing. *Mercenary 2.*
- **Hermit's exchange happens at the end of the Buy phase only if nothing was gained in that Buy
  phase**, and only if Hermit is still in play: Throne Room on it exchanges it once, and played by
  Band of Misfits it stays in the Supply. Exchanging isn't gaining. Its trash is optional, from the
  discard pile or the hand, and never a Treasure. *Hermit (2022).*
- **Pillage does nothing unless it trashes itself** (2019 version): Throne Room on it works once,
  and Band of Misfits playing it does nothing. Only players with 5 or more cards in hand reveal
  and discard, a card the attacker chooses. *Pillage 1–2.*
- **Urchin's trash is only for another Attack card**, not Throne Room playing the same Urchin
  again, and only while it's in play. It happens before that Attack does anything. *Urchin 1–3.*
- **The Ruins pile is in the Supply when any Kingdom card is a Looter**, by its printed type (also
  as Ferryman's pile): as many Ruins as there are Curses, dealt from
  the 50 shuffled, after the Curses. Only its top card is seen; the card list players get still
  names all five kinds, so it doesn't give away which were dealt. It's an Action pile costing $0
  that can be bought, and counts as an empty Supply pile once empty. *Rules § "Special setup";
  § IV "Split piles".*
- **A Ruins belongs to the Ruins pile**, where it started, though it isn't named after it: returned,
  it goes on top. Gaining "a Ruins" gains whichever is on top. *Split piles.*
- **Ruins are gained in turn order** (Marauder, Cultist), which matters since they differ, and
  Marauder's go to the others even with no Spoils left. *Marauder; Cultist.*
- **Cultist's second Cultist is an Attack of its own**: a Moat must be revealed again, and it uses
  no Action. Trashed, Cultist draws 3 for whoever trashed it. *Cultist.*
- **Death Cart gives $5 only if it trashes something** (2019 version): itself, while it's still
  where it was played, or an Action from your hand. Throne Room on it can trash it once; Band of
  Misfits can't trash the Supply's copy. Gaining it gains the top 2 Ruins, one at a time. *Death
  Cart (2019).*
- **The Knights are one shuffled pile** of the ten, chosen for a kingdom as "Knights", a $5
  Action–Attack–Knight pile by its Randomizer; one Knight's name can't be chosen on its own.
  Only the top Knight is seen, bought or gained (Squire's Attack can be it), and Sir Martin on
  top costs $4. *Knight; Rules § IV, "Split piles".* (`KnightsTest`)
- **A Knight's attack**: each other player in turn reveals their top 2 cards, trashes one costing
  $3 to $6 of their choice (with one in range, that one), and discards the rest. If any card
  trashed by this is a Knight, the Knight played is trashed too, once, if it's still in play:
  Throne Room's second play still attacks but can't trash it again, and a Knight played by Band
  of Misfits stays on its pile. A Knight Dame Anna trashes from your own hand doesn't count.
  *Knight; Dame Anna.*
- **Sir Michael**: every other player discards down to 3 before anyone reveals; it's one Attack,
  so a Moat revealed for it covers both. *Sir Michael.*
- **Sir Vander** gains a Gold for whoever trashes it: the victim, when another Knight's attack
  trashes it, or its player, when its own attack does. *Sir Vander; When you trash this.*
- **Shelters replace the 3 starting Estates**, and the Estate pile in the Supply is the usual size.
  Whether a game has them is decided at random by the kingdom's share of Dark Ages cards, with a
  kingdom card picked of its own (not the one picked for Colonies). *Rules § "Special setup".*
- **Shelters belong to no pile**, so they can't be returned to one (Ambassador) or exchanged.
  *Rules § "Exchanging" IV.*
- **Hovel reacts to any Victory card its owner gains, on anyone's turn** (2022 version: when-gain,
  not when-buy), once per card gained. *Hovel (2022).*
- **Overgrown Estate's +1 Card goes to whoever trashes it**, which under Swindler is the victim:
  each other player trashes their own top card. *Overgrown Estate; Swindler.*

### Adventures
*Rules: each card's Card Reference entry; Durations; Get from deck, then discard.*
(`AdventuresTest`, rounds 1 to 4 so far)

- **Treasure Trove gains its Copper even with no Golds left.** *Treasure Trove.*
- **Magpie: a revealed Treasure goes into the hand, and anything else back on top.** An Action
  or Victory card also gains a Magpie, one Magpie for a card with both types (Mill). A card that's
  a Treasure and a Victory card (Harem) does both; untested, since no such card is in yet. *Magpie.*
- **Port's when-gain gains a Port whose own when-gain doesn't trigger**, so no third one: the
  gain is told not to raise that card's own when-gain ability (`gainWithoutItsWhenGain`), and
  other players' when-gain responses still see it. Its pile has 12 cards, as the setup rules
  say. *Port; Special setup.*
- **Raze may trash itself or a card from hand**, and looks at one card per $1 of the trashed
  card's cost now (Bridge: a Gold looks at 4). Played again by Throne Room after trashing itself,
  it offers only the hand, and choosing nothing is choosing Raze, which it can't trash: nothing
  happens, and +1 Action still comes. *Raze.*
- **Artificer discarding nothing may gain a card costing exactly $0**, onto the deck. The gain
  is optional. *Artificer.*
- **Miser's option says what it pays now**; only Coppers on the Tavern mat count (not Distant
  Lands). With no Copper in hand, putting one there does nothing. *Miser.*
- **Storyteller plays up to 3 Treasures, then draws 1, then pays all its $**, the $ made before
  it included, for a card each. Potions aren't $, so they'd stay (untested). *Storyteller.*
- **Amulet, Dungeon: each time is a choice of its own**, now and next turn. *Amulet; Dungeon.*
- **Gear setting nothing aside isn't a Duration that stays**: it's discarded this turn. The
  cards it sets aside are face down. *Gear.*
- **Haunted Woods and Swamp Hag trigger on a gain of a card that was bought**, on any turn while
  they last, and not on other gains (Workshop). Haunted Woods' victim puts the whole hand onto the
  deck in any order. Two Swamp Hags mean two Curses for each card bought. They stop at the start
  of their player's next turn. *Haunted Woods; Swamp Hag.*
- **Messenger's when-gain needs it to be the first card gained in its player's own Buy phase**:
  bought after another card, or gained in the Action phase (Workshop), it does nothing. The others
  gain a copy only of a card actually gained. *Messenger.*
- **The Journey token starts face up, so a player's first Giant or Ranger turns it face down.**
  It's one token per player, which both cards turn. Giant's victim with no card to reveal, even
  after shuffling, gains a Curse; one costing $3 to $6 is trashed; any other is discarded and
  gains a Curse. *Giant; Ranger; Journey token.*
- **Hireling's +1 Card comes at the start of each of its player's turns for the rest of the
  game**, and it stays in play for good. Throne Room on it gives +2 Cards each turn and stays
  too. Played at the start of a turn (Farmhands), it draws that turn already, unlike "your next
  turn" abilities. Moved out of play, it stops after that turn (2025 rule). *Hireling; Rules §
  "Play a card at the start of your turn".*
- **Caravan Guard played against another player's Attack** draws its card then; its +1 Action
  does nothing on their turn; it stays in play through their Clean-up and gives +$1 at the start
  of its player's turn, then is discarded in that turn's Clean-up. Several can be played against
  one Attack, one drawn by another included, and none against your own. *Caravan Guard; Rules §
  "Reaction that plays itself".*
- **Calling a Reserve card isn't playing it**: it moves from the Tavern mat into play, uses no
  Action, isn't counted among the cards played this turn, and sets off nothing a play does. It's
  discarded in that turn's Clean-up, which is another player's when called on their turn
  (Duplicate). *Rules § "Reserve cards".*
- **A Reserve card played at the start of a turn can be called in that same start of turn**
  (Farmhands playing a Guide). *Rules § "Play a card at the start of your turn".*
- **A Reserve played again by Throne Room goes to the mat only once**; the second play can't move
  it (Distant Lands, and every Reserve the same way).
- **Coin of the Realm and Royal Carriage are called after an Action card is played**, several
  for one Action. Not after a Treasure, and not after a card is called. Coin of the Realm's call
  gives +2 Actions and no $. *Coin of the Realm; Royal Carriage.*
- **Coin of the Realm is only offered when calling it now could matter** (expected, not a rule):
  with no Action left, in your Action phase, an Action in hand to use the Actions on, and not
  partway through resolving another play. The window comes back after every Action, so waiting
  never loses anything, and an Estate with Inheritance playing a Throne Room's card twice would
  otherwise ask three times. Inside Throne Room the Actions look like 0 but its second play is
  free, so it's offered once, after Throne Room. *Coin of the Realm; `TurnRecord.playsResolving`.*
- **Royal Carriage replays only a card still in play** (not one that put itself on a mat,
  Island; not itself, which is on the Tavern mat by then). It's a throne-room, so it stays in play
  with a Duration it replays until the Duration is done. *Royal Carriage; Rules § "Play a card
  multiple times".*
- **Duplicate is called for a card costing up to $6 when gained**, on anyone's turn; the copy is
  a gain too, so a second Duplicate can be called for it. *Duplicate.*
- **Wine Merchant is discarded from the mat, not called**, at the end of its player's Buy phase
  with $2 or more unspent. *Wine Merchant.*
- **A Traveller is exchanged when discarded from play**, in Clean-up as at any other time, and
  only then: not from the hand. Exchanging isn't gaining, so nothing that responds to a gain is
  offered (Watchtower), and the turn gained nothing. It's offered only while the card is still in
  the discard pile it went to and its upgrade's pile has one, and the player may keep it instead.
  Page and Peasant bring their lines' piles outside the Supply, 5 cards each. *Rules §
  "Travellers"; "Exchanging".*
- **Treasure Hunter counts what the player to the right gained on their last turn**, in any phase,
  and nothing with no such turn yet. *Treasure Hunter.*
- **Warrior discards one card at a time per Traveller in play, itself included**, and trashes each
  only if it's still in the discard pile and costs $3 or $4. *Warrior.*
- **Soldier counts other Attacks in play**, not itself. *Soldier.*
- **Champion's +1 Action comes before the Action card does anything**, even before Reactions to
  an Attack: so it comes before Snowy Village, which then stops later ones that turn. Not for
  itself on its first play; played twice by Throne Room, the second play already gets +1, and
  later ones +2. It stays in play for good, with the Throne Room, and keeps others' Attacks off its
  player for the rest of the game. *Champion; Snowy Village.*
- **"Gain a copy" is only from the Supply** (`gainCopyOf`), and only when the top card of that
  pile has the name: Disciple playing a Soldier gains no Soldier, and Mint, Talisman, Ambassador,
  Jester, Messenger and Duplicate work the same way. *Rules § "Gain a copy".*
- **Bridge Troll's −$1 cost and +1 Buy come now and again at the start of its player's next turn**,
  each for that turn only. *Bridge Troll.*
- **The −$1 token comes off the next +$1 or more**, from an Action or a Treasure, and goes back;
  +$0 leaves it, and taking it again while held does nothing. Coffers spent count as +$ too
  (`CoffersTest`). *Rules § "−$1 token".*
- **The −1 Card token is removed in place of the first card drawn**, before any shuffle: drawing
  1 draws nothing, even with no cards to draw, and a shuffle doesn't happen for it. It applies to
  the Clean-up draw too, and putting it there again while it's there does nothing. Revealing or
  looking at cards leaves it. A card that draws until the hand has so many (Library, Watchtower,
  Jack of All Trades: `drawUntil`) loses one draw to it and still draws up to its number; with the
  hand full already, it leaves the token. *Rules § "−1 Card token".*

#### Adventures Events
*Rules § "Events and Projects"; each Event's Card Reference entry.* (`EventsTest`, `MissionTest`)

- **Buying an Event isn't buying a card**: it uses a Buy and its cost, gains nothing, and nothing
  that responds to buying or gaining a card sees it (no `CardBought`). Its cost is never
  changed: Bridge lowers the cards' costs and not an Event's. *Rules § "Events and Projects".*
- **An Event can be bought as often as there are Buys**, and a "once per turn" one only once in a
  turn: after Borrow it isn't offered again, while Quest is. Borrow's and Save's +1 Buy, and
  Scouting Party's, make up for the Buy they took; Travelling Fair leaves one more. *Borrow;
  Save; Travelling Fair.*
- **"Once per game" is for each player**: after buying one, a player isn't offered it again,
  this turn or later, while the others still are (`OncePerGameTest`, with an Event made up for
  it, since none we have says it). *Rules § "Events and Projects".*
- **Alms checks the cards in play**: with a Treasure there it does nothing. *Alms.*
- **Ball gains 2 cards even with the −$1 token already taken.** *Ball.*
- **Bonfire trashes only Coppers from play** (2022 wording). *Bonfire.*
- **Borrow gives +$1 only when it puts the −1 Card token on the deck**; with it already there,
  only +1 Buy. *Borrow.*
- **Expedition adds 2 to whatever Clean-up draws**: twice, 4; with Outpost, 3 + 2. *Expedition.*
- **Mission's extra turn bans buying cards, not Events**, and only in that turn; bought in the
  extra turn, it gives no third turn in a row (2023 wording, Outpost's condition). *Mission;
  Outpost 4–5.*
- **Pilgrimage turns the Journey token over whatever turned it last**, and does something only
  when that leaves it face up: a copy each of up to 3 differently named cards in play, from the
  Supply only (Spoils from play gains nothing). Every card in play is offered, any copy, with
  the rule that the names differ (`CardRule.DifferentNames`), which also caps the choice at the
  number of names. All are chosen first, then gained in the order named, which the prompt says. A copy of a chosen card is gained even if an earlier gain took
  that card out of play (Mandarin putting the Treasures onto the deck). *Pilgrimage 4.*
- **Quest discards what it can of the choice, and gains a Gold only for all of it**: one Curse is
  discarded for nothing, and 6 cards asked of a smaller hand are all discarded for nothing.
  *Quest.*
- **Raid isn't an Attack**: Moat isn't revealed, and Champion and Lighthouse don't stop it. It
  gains a Silver per Silver in play. *Raid.*
- **Save's card is set aside face down and comes back after Clean-up draws**, so the next hand
  has 6 cards. *Save.*
- **Scouting Party discards 3 of the 5 it looks at**, or all of them with 3 or fewer, and puts the
  rest back in any order. *Scouting Party; Rules § "Get from deck, then discard".*
- **Trade trashes first, all at once, then gains a Silver per card trashed.** *Trade.*
- **Travelling Fair's when-gain lasts the turn**, for each card gained, bought or not, which may
  go onto the deck. *Travelling Fair.*

#### Adventures tokens on piles
*Rules § IV, "Adventures tokens" and "Split piles: Pile type and cost"; each token's entry; Teacher;
Seaway.* (`PileTokensTest`)

- **A token goes on any Action Supply pile, an empty one too**, by the pile's type (a split pile's
  Randomizer), not its top card's, and never on Copper's or Estate's. It stays when the cards
  leave, and moves only when put somewhere else. *"Adventures tokens".*
- **A "+" token's bonus comes first, each time its owner plays a card from the pile**: before the
  card's instructions and before other players react to an Attack (Moat is revealed after the
  +1 Card is drawn), once per play (Throne Room: twice), for any card that belongs to the pile,
  the pile emptied or not. Other players' tokens do nothing for you. *"Adventures tokens".*
- **The −$2 cost token lowers the cost of cards from its pile on its owner's turns only**, for
  everyone's cards then, along with Bridge and the rest, and never below $0. *Your −$2 Cost
  token.*
- **The Trashing token triggers when its owner gains a card from its pile**: from anywhere (the
  trash too) and on anyone's turn, and the trashing is optional. Another player gaining from the
  pile, or its owner gaining from another pile, does nothing. *Your Trashing token (2022
  wording).*
- **Seaway moves the +1 Buy token only if it gained a card**, to that card's pile. *Seaway.*
- **Teacher moves one of the four "+" tokens to a pile with none of its player's tokens**: their
  −$2 cost and Trashing tokens count, other players' don't. Disciple exchanges for it. *Teacher.*
- **Expected, not tested**: a card played while left where it is (Band of Misfits from the
  Supply) gets the token's bonus like any other play of a card from the pile; Seaway's token stays
  put if the pile's cards cost more later; a +1 Action token's bonus on another player's turn
  (Caravan Guard) does nothing useful.

#### Inheritance and the Estate token
*Rules: Inheritance and Your Estate token in the Card Reference; § VII, "Play a card while leaving
it".* (`InheritanceTest`)

- **Inheritance sets aside an Action from the Supply costing up to $4, not a Command or a
  Duration**: it isn't gained, and stays the buyer's card (it scores for them). *Inheritance.*
- **During the turns of a player with their Estate token out, every Estate is an
  Action–Victory–Command card**: anyone's, wherever it is (the Supply and the trash too); not on
  other players' turns, unless they have one out too. The Estate pile stays a Victory pile.
  *Your Estate token.*
- **An Estate played as an Action plays the card with its player's Estate token, leaving it set
  aside**: from the Action phase, with Throne Room (twice), and a card that would move itself
  (Feast) can't, though the rest of it happens. *Your Estate token; "Play a card while leaving it".*
- **Another player's Estate played on the owner's turn plays that player's own card**, or does
  nothing if they have no Estate token. *Your Estate token.*
- **Band of Misfits can't play an Estate from the Supply on the owner's turn**: it's a Command
  card then. *Your Estate token.*
- **Expected, not tested**: Estates aren't Actions when Vineyards are scored, at the end of the
  game, when it's no one's turn; the card with the Estate token gives no when-gain, Reaction or
  other ability to the Estates, since they only play it.

### Debt (Empires)
*Rules: Debt (§ Empires); Card costs; Possession; Capital, Engineer and Annex.* (`DebtTest`,
`EmpiresTest`, `PossessionTest`, `RemoteDeciderTest`)

- **A cost has three parts, $, Potion and Debt, compared part by part**, as with Potions. "Up to
  $5" (Workshop, Overlord) allows no Debt, so never Engineer (4D). A lower cost is no part higher
  and one lower: Copper ($0) costs less than Engineer ($0 4D), but Silver ($3) and Engineer are
  neither more nor less than each other. `CostRelation.allows`, on `Cost` values.
- **A remodel keeps the Debt in its limit**: trashing Engineer, Remodel gains a card costing up
  to $2 4D, so Engineer or Estate, not Silver. A fixed limit has none.
- **Cost changes touch only $** (Bridge): Engineer still costs 4D.
- **Buying a card or Event with Debt in its cost takes that Debt**, and pays only the $ part. The
  Debt is taken as it's bought, before the card is gained.
- **While you have Debt you can't buy cards or Events**, until it's all paid off. Other ways of
  gaining are fine.
- **Debt is paid off with $, 1 for 1, at any time in your own turn** (2024): at any question, as
  Coffers are spent, and the question is asked again. Since there'd be no buy question to pay at
  while you have Debt, you're asked how much to pay off before each buy; and once more as the last
  thing in your turn, after Clean-up's draw, for Debt taken in Clean-up (Capital), with the $ you
  have left. Neither is asked without both Debt and $.
- **Never on another player's turn, and never more than you have Debt and $ for**: the engine
  refuses both.
- **Possession**: Debt the possessed player would take, the possessing player takes ("any cards
  or Debt they would get, you get instead"), and can't pay it off then, not having a turn. They can
  have the possessed player pay off that player's own Debt with that turn's $, never their own.

### Empires
*Rules: each card's Card Reference entry.* (`EmpiresTest`)

- **Engineer can trash itself only on its first play** under Throne Room, but each play gains.
  It gains up to $4, so never a Debt card.
- **City Quarter counts the Actions in the hand it reveals**, after its +2 Actions, and draws
  that many: none, with none.
- **Royal Blacksmith discards every Copper in hand**, drawn or not.
- **Overlord is Band of Misfits up to $5**: no Command, no Duration, no Debt or Potion in the
  cost, played from the Supply and left there.
- **Capital gives its 6 Debt when discarded from play**, in Clean-up as usual: once per discard,
  so played twice it still gives 6; and none if it's left play some other way first (Mint's
  trashing, when gained). Its Debt can then be paid off with $ left over, at the end of the turn.
- **Annex leaves up to 5 cards in the discard pile, chosen, and shuffles the rest into the deck**,
  which is shuffled even when none are (an empty discard pile) and when the discard pile has 5 or
  fewer (if you choose to leave none). The Duchy is gained after. *Annex 1.*
- **Triumph counts every card gained this turn, the Estate included**, and gives nothing if no
  Estate was gained.
- **Wedding gives its VP even with no Gold left.**
- **Archive sets aside what it can**, up to 3, and puts one into the hand now and one at the start
  of each later turn while any are left: it stays in play exactly that long, and leaves in the
  Clean-up of the turn it gives the last one (this turn, with none). The last card needs no
  choosing. Under Throne Room each play keeps its own 3, and the Throne Room stays as long as
  either.
- **Chariot Race compares current costs, part by part**: its card must cost at least as much in
  every part and more in one (0 and 4D is more than $0; 8D isn't more than $3, nor less). No card
  on either side gives nothing, and so does the −1 Card token taking its draw. The other
  player's card goes back on top.
- **Charm's gain is the next gain only, of a differently named card with the gained card's cost
  then.** Several Charms all answer that same gain, so each may take a copy of what another took
  but never the gained card's name: a Charm that has triggered is used up, and the card another
  Charm gains doesn't set it off (see Triggers).
- **Crown plays a Treasure twice in the Buy phase and an Action twice otherwise** (the Action
  phase, or played by Throne Room there). Throne Room + Crown plays two Actions twice each.
  Played in the Buy phase it still counts as an Action played, so it can be the Action Enchantress
  replaces.
- **Enchantress replaces what the first Action each other player plays on their own turn does**:
  +1 Card and +1 Action instead. Only that: the play counts, Reactions to it still happen, and
  abilities after it is played do too. Two Enchantresses replace it once. A replaced Duration
  sets nothing up and is discarded that turn. The Enchantress player's own Actions aren't
  affected, and from the start of their next turn nobody's is.
- **Forum's +1 Buy is when you gain it**, so buying it gives the Buy back; on another player's
  turn it gives nothing.
- **Groundskeeper's +1 VP is per Victory card gained this turn**, from each play (Throne Room:
  +2 each), and none on later turns.
- **Legionary's Attack needs a Gold revealed from the hand**, which stays there; without one
  (or if you choose not to) it's just +$3. Each other player discards down to 2, then draws.
- **Sacrifice gives what each type of the trashed card says**, so Great Hall gives +2 Cards,
  +2 Actions and +2 VP; a Curse gives nothing.
- **Advance gains only if it trashed an Action**, and **Ritual trashes only if it gained the
  Curse**; Ritual's VP are the trashed card's $ cost. **Dominate's VP need the Province.**
- **Banquet gains its non-Victory card even with no Coppers left**, and **Conquest counts the
  Silvers gained before it this turn**, so with one already it gives 3 VP.
- **Delve's +1 Buy gives back the one buying it used**, so with $4 it can be bought twice.
- **Salt the Earth trashes a Victory card from the top of a Supply pile**, and **Windfall gains
  only with both the deck and the discard pile empty**.

#### Empires' split piles and Castles
*Rules § IV, "Split piles"; Castles; each card's Card Reference entry.* (`EmpiresSplitPilesTest`)

- **A split pile is five of its cheaper card on five of the dearer**, not shuffled, so anyone may
  look through it (a view lists its cards, top first). Its cost and types are the Randomizer's,
  which are the cheaper card's; only the top card can be bought or gained, and each card belongs
  to the pile it started in. It's chosen for a kingdom by its name or the card it's named after
  first ("encampment"), not by the other card.
- **The Castles are sorted by cost, cheapest on top**: twelve with 3 or more players (two each of
  Humble, Small, Opulent and King's), one of each with 2. The pile is a $3 Victory–Castle pile.
- **Encampment gives +2 Actions whether or not it's kept.** Without a Gold or Plunder revealed
  from the hand, it's set aside and goes back on top of its pile at the start of Clean-up (on top
  of the Plunders, if the Encampments are gone). Played again after it's set aside (Throne Room),
  it can't be set aside again, and goes back once.
- **Patrician's revealed card goes into the hand if it costs $5 or more**, Debt and Potions aside;
  otherwise it stays on top of the deck.
- **Emporium's +2 VP needs 5 Action cards in play when it's gained**, whatever kind.
- **Catapult gives +$1 even with nothing to trash.** With a Treasure costing $3 or more, each other
  player gains a Curse, and only once all have do they each discard down to 3.
- **Rocks gains its Silver onto the deck only in its owner's own Buy phase**; otherwise into the
  hand, on another player's turn too. Trashing it does the same.
- **Gladiator's +$1 and trashing happen unless the player on the left reveals a copy**: also when
  either hand is empty. It trashes a Gladiator from the pile only if one is on top.
- **Fortune doubles the $ once a turn**, whichever Fortune does it; another gives only +1 Buy. The
  doubling isn't +$, so the −$1 token doesn't take from it. Gaining it gains a Gold per
  Gladiator in play.
- **Humble Castle and King's Castle count Castles you have, themselves included.**
- **Crumbling Castle's +1 VP and Silver come when it's gained and when it's trashed**, the VP even
  with no Silver left.
- **Small Castle can trash itself only while it's in play**: under Throne Room the second play may
  trash only a Castle from the hand, or nothing. A Castle trashed gains a Castle (the one on top).
- **Haunted Castle does something only when gained on its owner's own turn**: a Gold, and each
  other player with 5 or more cards in hand puts 2 of them onto their deck, in an order they
  choose. It isn't an Attack, so Moat doesn't stop it.
- **Grand Castle counts Victory cards in the revealed hand and in every play area**, anyone's.

#### Empires' tokens on piles
*Rules § II, "Common tokens"; each card's Card Reference entry; Tax (current version); Possession 7.*
(`EmpiresTokensTest`, `TaxTest`)

- **Farmers' Market goes by the VP on its pile before it adds one**: with 0 to 3, it adds 1 and
  gives +$1 per VP there after (so $1, $2, $3, $4); with 4 or more, it takes them all, gives no $
  and trashes itself, and the count starts again. +1 Buy either way. Played again by Throne Room
  after trashing itself, it adds 1 and gives $1. Its pile being empty changes nothing.
- **Temple gives +1 VP and adds 1 VP to its pile even with nothing trashed**: it trashes 1 to 3
  differently named cards (so a hand of copies trashes one), all at once. Gaining a Temple, by any
  means and on any turn, takes the VP from its pile.
- **Wild Hunt's draw adds 1 VP to its pile; its VP come only with the Estate**: with no Estate
  left to gain, the VP stay.
- **Tax's Debt is taken on gaining, in the gainer's own Buy phase only**, bought or not, from the
  pile the card belongs to, wherever it was gained from (the trash too). Gaining in the Action
  phase, or on another player's turn, takes nothing. Buying Tax adds 2 Debt to any Supply pile;
  its setup put 1 on each.
- **"The Farmers' Market pile" is that card's pile, whatever plays it**: Overlord, which plays
  the Farmers' Market from the Supply leaving it there, adds to and takes from its pile; with 4 or
  more it takes them, though it can't trash the card. *Farmers' Market.* (`Overlord playing
  Farmers' Market …`)

#### Empires' Landmarks
*Rules § IV, Landmarks; § II, Setup of landscape cards and Game end; each Landmark's Card
Reference entry (Basilica, Colonnade, Defiled Shrine and Mountain Pass: current versions);
Possession 4–5.* (`EmpiresLandmarksTest`: `LandmarkScoringTest`, `ArenaTest` and one class per
Landmark that gives VP as things happen)

- **Setup**: Arena, Basilica, Baths, Battlefield, Colonnade and Labyrinth start with 6 VP per
  player; Aqueduct puts 8 on the Silver and Gold piles; Defiled Shrine 2 on each Action Supply
  pile that isn't a Gathering one (Farmers' Market's, which use VP of their own), Ruins counting
  as an Action pile; Obelisk picks one Action Supply pile (at random, or the one named with
  `--setup`), Ruins and split piles included.
- **Taking VP from a Landmark takes what's left**: with 1 VP on Battlefield, gaining a Victory
  card takes 1. With none left, the Landmark does nothing, except Arena, which still asks: an
  Action card can be discarded for nothing (Weaver's when-discard ability can make that worth
  doing).
- **Arena asks at the start of every Buy phase**, before any Treasures are played, and only the
  player whose turn it is.
- **Basilica goes by the $ left after the buy** ($2 or more), and only for a card gained in your
  own Buy phase: a gain outside it, or on another player's turn, takes nothing.
- **Baths at the end of the turn of a player who gained nothing**, only for them.
- **Battlefield and Aqueduct on anyone's turn**: gaining a Victory card takes Battlefield's 2 and
  all of Aqueduct's; gaining a Treasure moves 1 VP from its pile to Aqueduct when the pile has
  some (Silver and Gold), and Defiled Shrine likewise for an Action card.
- **Colonnade needs a copy of the gained Action card in play**, in your own Buy phase.
- **Defiled Shrine's VP go to a player gaining a Curse in their own Buy phase**, so a Curse a
  Witch gives doesn't take them.
- **Labyrinth: your 2nd gain on your own turn only**, not the 3rd, and not gains on another
  player's turn.
- **Mountain Pass: only the first Province gained in the game, even if no one bids**. Right after
  that gain, each player bids once, starting with the player to the gainer's left and ending with
  the gainer: a number of Debt higher than the high bid so far, up to 40, or pass. The high bidder
  takes +8 VP and that much Debt.
- **Tomb gives +1 VP per card trashed, to the player trashing it**, from the Supply too (Lurker).
- **The scoring Landmarks count every card the player has**, like Victory cards:
  - Bandit Fort −2 per Silver and Gold.
  - Fountain 15 with 10 or more Coppers.
  - Keep 5 per Treasure no one has more copies of, ties counting for all.
  - Museum 2 per differently named card.
  - Obelisk 2 per card from its pile, both halves of a split pile.
  - Orchard 4 per Action card with 3 or more copies.
  - Palace 3 per set of Copper, Silver and Gold.
  - Tower 1 per non-Victory card whose Supply pile is empty.
  - Triumphal Arch 3 per copy of the Action card with the 2nd most copies (either one of a tie;
    nothing with only one kind).
  - Wall −1 per card after 15.
  - Wolf Den −3 per card with exactly one copy.
- *Expected*: **under Possession, Basilica, Colonnade, Defiled Shrine and Labyrinth do nothing for
  a card the possessed player would gain** (*Possession 4*): it's the possessing player's gain, on
  another player's turn.

#### Villa and Donate
*Rules: Villa; Cavalry 3–6, 9–11 (which Villa works like); Donate (current version); Treasury;
Possession 4.* (`VillaTest`, `VillaArenaTest`, `DonateTest`, `PossessionTest`)

- **A Villa gained in your Buy phase takes you back to your Action phase at once**, keeping your
  Actions, Buys and $, plus its +1 Action: it's in your hand to play. What was resolving finishes
  (in the Action phase: a later gain there counts as one), then nothing more is played or bought,
  the Buy phase ends, and the Action phase and another Buy phase follow. A turn can do this any
  number of times.
- **Start-of-Buy-phase abilities happen again in the next Buy phase** (Arena asks twice);
  start-of-turn abilities don't.
- **End-of-Buy-phase abilities happen at the end of each Buy phase this turn** (*Cavalry 4*, the
  2022 ruling): Treasury, Merchant Guild and Hermit. "In it" is that Buy phase alone: a Victory card
  gained in the first doesn't stop Treasury at the end of the second. Treasury put onto the deck
  the first time can't move the second.
- **Gained in the Action phase, or at the start of the turn, a Villa goes into the hand with +1
  Action**, and the phase stays.
- **Moved first by Watchtower, a Villa stays where it went**, but the +1 Action and the return
  still happen.
- **Gained on another player's turn, it goes into its gainer's hand, and that's all**: the +1 Action
  does nothing then. Under Possession, a Villa the possessed player buys is the possessing
  player's, so it goes into their hand, and no one goes back to an Action phase.
- **Donate happens at the start of your next turn, before every other start-of-turn ability**
  (Durations): your deck and discard pile go into your hand, you trash any number of cards from
  it (none is fine), and the whole hand is shuffled into your deck and 5 drawn. So a Caravan's +1
  Card comes after, for 6 cards.

### Nocturne
*Rules § IV, "Night cards" (the Night phase); each card's entry.* (`NocturneTest`)

- **Only a game with a Night card has a Night phase**: anything in the game with the Night type,
  a Kingdom card or one outside the Supply (Ghost, from Exorcist). It comes after the Buy phase
  and its end-of-Buy abilities, before Clean-up. Without one, a turn's phases are as before.
- **Night cards are played in the Night phase, one at a time, as many as you like**, using no
  Actions; they aren't offered in the Action phase (Ghost Town and the others aren't Actions). One
  gained to your hand in the Night phase can be played then (Devil's Workshop gaining a Night
  Watchman).
- **Night Watchman, Ghost Town, Den of Sin and Guardian are gained to your hand**, bought or
  gained any other way, unless the gain names another place (onto the deck).
- **Guardian is Lighthouse at night**: until your next turn, other players' Attacks don't affect
  you; then +$1.
- **Cobbler's gain at the start of your next turn goes to your hand.**
- **Monastery counts the cards you've gained this turn as it's played**, and trashes that many at
  most, one at a time, each from your hand or a Copper you have in play; you may stop early. With
  nothing gained it asks nothing.
- **Crypt sets aside non-Duration Treasures from play**, face down, any number; it stays in play
  while any remain, and at the start of each of your turns you put one into your hand (the last
  without a choice). Setting aside none, it's discarded that turn. *Crypt (2022 version).*
- **Raider: each other player with 5 or more cards in hand discards a copy of a card you have in
  play**, their choice of which, Raider itself included; with none, they reveal their hand. Then
  +$3 at the start of your next turn.
- **Devil's Workshop counts the cards you've gained this turn so far**: none, a Gold; one, a card
  costing up to $4; two or more, an Imp.
- **Exorcist trashes a card from your hand and gains a cheaper Spirit**, from the three Spirit
  piles (outside the Supply: Imp 13, Ghost 6, Will-o'-Wisp 12). Trashing a $0 card gains nothing.
  Devil's Workshop brings the Imp pile too; a game has it once.
- **Imp plays an Action from your hand you don't have a copy of in play** (another Imp can't be).
- **Will-o'-Wisp reveals your top card and takes it if it costs $2 or less**; otherwise it stays
  on top.
- **Ghost sets aside the first Action it reveals** and discards the rest; at the start of your next
  turn it plays that Action twice, using no Action. With no Action found it's discarded that turn.
  If the Action is a Duration, Ghost stays in play as long as it does. *Ghost; Throne Room.*

#### Nocturne's Actions, Changeling and Necromancer
(`NocturneActionsTest`, `ChangelingTest`, `NecromancerTest`)

- **Conclave, Imp and Shop play an Action with no copy in play, by name**, as the play area is
  then: the card being played is in play, so it never allows another of itself. Conclave's +1
  Action comes after the card it played, and only if it played one.
- **Tragic Hero checks the hand after drawing**: with 8 or more cards, it trashes itself and
  gains a Treasure from the Supply. The gain doesn't depend on the trashing, so Throne Room +
  Tragic Hero gains two Treasures, though it's trashed only the first time. *Tragic Hero.*
- **Faithful Hound discarded other than in Clean-up, on anyone's turn, may be set aside**, and
  goes into its owner's hand at the end of that turn: after Clean-up's draw on their own turn,
  at the end of the other player's turn on theirs. Discarded in Clean-up, it isn't offered.
  *Faithful Hound; When you discard this.*
- **Changeling, played, trashes itself first**, then gains a copy of a card you have in play,
  from the Supply only. *Changeling; Gain a copy.*
- **With Changeling in the game, every player gaining a card costing $3 or more may exchange it
  for a Changeling**, on anyone's turn: the card goes back to its pile from wherever it was gained
  to (the hand, for a Den of Sin), and the Changeling goes to the discard pile. The card was
  still gained (the turn's gains count it); the Changeling wasn't. Not offered for a Changeling,
  with none left, or for a card with no pile (Zombies). *Changeling 1–4; Exchanging.*
- **The Zombies start in the trash** when Necromancer is in the game, and belong to no pile.
- **Necromancer turns the card face down before playing it**, so neither it nor a Necromancer it
  leads to can choose it again this turn; next turn it's face up. It's a non-Duration Action,
  played where it lies (`playLeavingIt`). Face down it's still seen by everyone, and the table's
  notes say which cards are. *Necromancer 1–3.*
- **Zombie Mason's gain is optional**, up to $1 more than the trashed card; Zombie Apprentice's
  trash is optional, and gives nothing without it; Zombie Spy looks (doesn't reveal) and its
  player chooses.

#### Nocturne's Heirlooms
(`NocturneHeirloomsTest`)

- **Each Kingdom card with an Heirloom in the game puts the Heirloom in every starting deck,
  instead of a Copper**: two such cards, two Heirlooms and 5 Coppers. "In the game" includes an
  extra pile: Secret Cave as Young Witch's Bane brings Magic Lamp. *Special setup (Nocturne).*
- **An Heirloom belongs to no pile**, so nothing can return or exchange it. *Special setup;
  Exchanging.*
- **The Heirlooms bring the piles they gain from**: Secret Cave the 12 Wishes for Magic Lamp,
  Cemetery the 6 Ghosts for Haunted Mirror. *Special setup.*
- **Shepherd's Victory cards are revealed as they're discarded**, any number, Treasure–Victory
  ones (Pasture) too, for +2 Cards each.
- **Secret Cave sets up +$3 only if 3 cards were discarded**: with 1 or 2 in hand, choosing to
  discard them discards them for nothing. Setting up nothing, it leaves play this turn. Throne
  Room + Secret Cave discarding 3 only once gives +$3 once, and both stay in play. *Secret Cave.*
- **Pooka can't trash Cursed Gold**, and gives nothing without trashing. Cursed Gold's $3 comes
  even with no Curse left. *Cursed Gold.*
- **Cemetery's trashing is up to 4, all at once**, and may be none. *Cemetery.*
- **Haunted Mirror's when-trash is its trasher's**: they may discard an Action card from their
  hand to gain a Ghost, once. It resolves before the rest of what trashed it (Pooka's +4 Cards).
  *Haunted Mirror; "Do X to".*
- **Pasture is a Treasure–Victory card**, $1 and 1 VP per Estate (by name, so not an Overgrown
  Estate).
- **Magic Lamp counts the cards in play that are the only copy of theirs, itself included**, and
  with 6 or more trashes itself; only if it was trashed does it gain 3 Wishes. *Magic Lamp;
  Effect when moved from play.*
- **Wish returns itself to its pile, and only if it went gains a card costing up to $6 to the
  hand**: Throne Room + Wish gives +1 Action twice but gains once. *Wish.*

#### Nocturne's Boons
*Rules: Boons and Hexes; Special setup; each card's entry.* `NocturneBoonsTest`.

- **A Fate card brings the 12 Boons and the Will-o'-Wisp pile**, for The Swamp's Gift; a game
  without one has no Boons. *Special setup.*
- **The Boon deck is reshuffled from its discard pile when it runs out**, and nobody may look
  through the discard pile: only its top Boon is shown. *Boons and Hexes.*
- **Receiving a Boon: it's taken, done, then discarded**, unless it says to keep it until
  Clean-up. Then it stays in front of its player until the first Clean-up that comes, another
  player's too, and is discarded there. *Boons and Hexes.*
- **The River's Gift draws at the end of the turn, after the Clean-up draw**, for whoever
  received it, whoever's turn it is. *The River's Gift.*
- **The Sky's Gift gains a Gold only if 3 cards were discarded**: with fewer in hand, they're
  discarded for nothing. *The Sky's Gift.*
- **The Earth's Gift discards a Treasure to gain a card costing up to $4**, the cap known as the
  Treasure is chosen. *"Do X to".*
- **Blessed Village's Boon is received now or at the start of the next turn**; till then it's
  in front of its player, and a "keep" Boon received then is kept until that turn's Clean-up.
  *Blessed Village.*
- **Druid receives a set-aside Boon without moving it**: the 3 stay set aside all game (9 in the
  deck), and none is kept until Clean-up. *Druid.*
- **Pixie discards the top Boon, and receives it twice only if it trashed itself**: Throne Room +
  Pixie trashes it on the first play, so the second play discards the next Boon and receives
  nothing. *Pixie.*
- **Tracker's ability lasts the turn and comes before its Boon**, so a card the Boon gains can go
  onto the deck. *Tracker.*
- **Sacred Grove's Boon may be received by each other player**, in turn order, unless it gives
  +$1 (The Field's and Forest's Gifts); it's discarded once, after all of them. A River's Gift
  received this way draws for that player at the end of the turn. *Sacred Grove.*
- **Idol counts the Idols in play, itself included**: odd receives a Boon, even makes the others
  gain a Curse. It's an Attack either way, so Moat can be revealed when it's played. *Idol.*
- **Pixie and Tracker bring their Heirlooms**, Goat and Pouch, into the starting decks in place
  of Coppers. *Special setup.*

#### Nocturne's Hexes and States
*Rules: Boons and Hexes; States and Artifacts; Special setup; each card's entry.* `NocturneHexesTest`, `FoolTest`.

- **A Doom card brings the 12 Hexes and the States they give** (Deluded/Envious, Miserable/Twice
  Miserable); only Fool brings Lost in the Woods. *Special setup.*
- **"Each other player receives the next Hex" takes one Hex for all of them**, which each
  affected player receives in turn and is then discarded once. It's taken even when every other
  player blocks it with Moat, and discarded. *Boons and Hexes.*
- **Receiving a Hex from an Attack is part of it; otherwise it isn't**: Moat can't block Cursed
  Village's or Leprechaun's. *Cursed Village; Leprechaun.*
- **Tormentor alone in play gains an Imp**; with any other card in play the others receive the
  Hex. It's an Attack either way. *Tormentor.*
- **Leprechaun counts the cards in play, itself included, after gaining the Gold**: exactly 7 gains
  a Wish; otherwise it receives a Hex. *Leprechaun.*
- **Vampire gains a card costing up to $5 other than a Vampire, then exchanges itself for a Bat**;
  Bat exchanges itself for a Vampire only if it trashed a card. *Vampire; Bat.*
- **Werewolf gives the Hex only in its player's Night phase, and draws 3 otherwise**; it's an
  Attack in any phase, so Moat can be revealed. *Werewolf.*
- **Bad Omens puts the deck into the discard pile without discarding**, then 2 Coppers from it onto
  the deck; with fewer, what there is, and the discard pile is revealed. *Bad Omens.*
- **Delusion and Envy give nothing to a player with Deluded or Envious.** *Delusion; Envy.*
- **Deluded and Envious are returned at the start of their holder's Buy phase**, and work for the
  rest of that turn: no buying Actions; Silver and Gold make $1. Taken in the Action phase, that's
  this turn; on someone else's turn, the holder's next. *Deluded; Envious.*
- **Famine shuffles the non-Actions into the deck**, even if that's none. *Famine.*
- **Fear asks only of a hand of 5 or more**, which discards an Action or Treasure or is revealed.
  Haunting, only of a hand of 4 or more. *Fear.*
- **Locusts gains a Curse for a Copper or an Estate**, by name; for anything else, a cheaper card
  sharing a type with it. *Locusts.*
- **Misery: Miserable (−2 VP), then flipped to Twice Miserable (−4 VP), then nothing.** *Misery.*
- **War trashes the first card costing $3 or $4 it reveals**, discarding the others. *War.*
- **Fool, for a player without Lost in the Woods, takes it from whoever has it** and takes 3
  Boons, received in the order chosen; with it, Fool does nothing, so Throne Room's second play
  does nothing. *Fool.*
- **Lost in the Woods may discard a card at the start of each of its holder's turns to receive a
  Boon.** *Lost in the Woods.*

### Renaissance

#### Villagers
*Rules: Coffers and Villagers (§ IV); Snowy Village; Possession.* `VillagersTest`,
`VillagersPossessionTest`.

- **Villagers can be spent at any question in your own Action phase**, in the middle of resolving
  a card too, for +1 Action each, and the question is then asked again. Not in the Buy phase, and
  not on anyone else's turn. *Coffers and Villagers.*
- **Out of Actions, the Action phase goes on while you have Villagers**: an Action played then
  spends one first. One is spent only when there's no Action left, and stopping keeps the rest.
  With no Action in hand, nothing is asked.
- **After Snowy Village, Villagers give no Actions** (they can still be spent, for nothing), so
  the Action phase stops when the Actions run out. *Snowy Village 3.*
- **Under Possession, the possessing player spends the possessed player's Villagers, never their
  own.** *Possession 8.*

#### Renaissance's cards that need only Coffers and Villagers
*Rules: each card's entry.* `RenaissanceTest`.

- **Throne Room on Acting Troupe gives 8 Villagers**, though it's trashed the first time.
  *Acting Troupe 1.*
- **Ducat makes no $.** Gaining it, you may trash a Copper from your hand; with none, nothing is
  asked. *Ducat 1–2.*
- **Lackeys' Villagers come with gaining it, on any player's turn**, to spend on the gainer's own.
- **Recruiter counts the trashed card's $ after cost changes** (after Bridge, a Silver gives 2), and
  a Potion in the cost gives none. *Recruiter 1.*
- **Sculptor's Villager is for a gained Treasure only**: none for an Action, and none when nothing
  was gained (Possession takes it). *Sculptor 2.*
- **Silk Merchant gives +1 Coffers and +1 Villager both when gained and when trashed.**
- **Spices' Coffers can be spent at once**, in the Buy phase it's gained in. *Spices.*
- **Villain's "costing $2 or more" counts $ only, after cost changes**: a card costing $0 and a
  Potion doesn't qualify, nor an Estate after Bridge, while a Silver still does. A victim with none
  reveals their hand; one with fewer than 5 cards isn't asked. *Villain.*

#### Renaissance's cards that need little else
*Rules: each card's entry; Advanced timing rules: Effects are immediate.* `RenaissanceTest`.

- **Throne Room on Experiment gives +4 Cards and +2 Actions**, returning it to its pile once: the
  second play can't move it. Gaining one gains a second, whose own when-gain doesn't happen.
  *Experiment.*
- **Hideout gains a Curse only for a trashed Victory card.**
- **Inventor's reduction comes after its gain**, so not for that gain; a second Inventor gains
  with the first's reduction ($5 Duchy for "up to $4"), and the reductions add up. *Inventor.*
- **Mountain Village draws only when the discard pile is empty**: with any card there, one is
  taken into the hand. *Mountain Village.*
- **Old Witch's victims may trash a Curse even with none left to gain.** *Old Witch.*
- **Patron gives +1 Coffers for each Patron its owner is made to reveal, in any player's Action
  phase**: from the deck (Seer), with the whole hand on another player's turn (Bureaucrat). Not
  in the Buy phase, not when discarded or trashed, and not to whoever reveals another player's
  card. Every reveal goes through one route, which opens a window for it (`CardsRevealed`).
  *Patron.*
- **Priest doesn't give +$2 for its own trash**, which comes before its ability; a second play
  (Throne Room) gets the first's +$2 for its trash, and afterwards each card trashed gives +$2 per
  Priest played. With nothing to trash, it still sets up the ability. *Priest.*
- **Scholar draws 7 with an empty hand too.** *Scholar.*
- **Seer's "costing from $2 to $4" leaves out a Potion or Debt in a cost** (Transmute, $0P). The
  rest go back in the order chosen. *Seer: card costs.*

#### Renaissance's abilities set up for later
*Rules: each card's entry; Durations that set aside cards; Play a card multiple times.*
`RenaissanceTest`.

- **Cargo Ship sets aside one card gained after it's played**: declining one leaves it for the
  next, and once one is set aside, later gains aren't asked about. It's a Duration only while it
  holds a card, so with none it's discarded this turn. Throne Room on it sets aside two, and stays
  in play with it. *Cargo Ship.*
- **Improve chooses from what Clean-up would discard from play**: itself, but not a Duration
  that's staying. **A Cargo Ship holding nothing can be Improved, and its ability can still set
  aside the card Improve gains, which then stays aside for the rest of the game**, since its Cargo
  Ship is gone. *Improve; Cargo Ship 6.*
- **Research sets aside a card per $1 the trashed card costs now** (fewer after Bridge), as many as
  the deck and discard pile have; with none (a $0 card), it's discarded this turn. *Research.*
- **Scepter replays only an Action played this turn and still in play**: not one that left play
  (Acting Troupe, trashed), nor a Duration still in play from an earlier turn. Replaying a Duration
  keeps Scepter in play with it. With nothing to replay, it's +$2 without asking. *Scepter.*

#### Artifacts
*Rules: States and Artifacts; each card's and Artifact's entry.* `RenaissanceTest`.

- **There's one of each Artifact, and taking one takes it from whoever has it**; its ability
  moves with it. *States and Artifacts.*
- **Border Guard puts one revealed card into the hand and discards the rest; a lone card just
  goes into the hand.** It takes Lantern or Horn only if it revealed as many as it should (2, or 3
  with Lantern), all Actions: with fewer cards to reveal, even after shuffling, there's no
  Artifact. *Border Guard; Lantern.*
- **Horn works in Clean-up, once a turn**: of two Border Guards discarded from play together, only
  one may go onto the deck, where the new hand draws it. *Horn.*
- **Flag Bearer takes the Flag when gained or trashed, not when played**; the Flag adds a card to
  the hand drawn in Clean-up. *Flag Bearer; Flag.*
- **Treasurer's options can each be chosen with nothing to do**; the Treasure from the trash goes
  into the hand. Key gives +$1 at the start of each of its holder's turns. *Treasurer; Key.*
- **Swashbuckler looks at the discard pile after drawing**: a draw that shuffled the whole
  discard pile in leaves it empty, so no Coffers. The Treasure Chest needs 4 Coffers counting the
  one just taken, and gains a Gold at the start of its holder's Buy phases. *Swashbuckler;
  Treasure Chest.*

#### Projects
*Rules: Projects (Renaissance); each Project's Card Reference entry.* `ProjectsTest`, `ProjectBotTest`,
and the setup in `KingdomTest` and `GameSettingsTest`.

- **Buying a Project takes a Buy and its cost, and puts one of the player's 2 cubes on it.** It's
  offered only to a player without a cube on it, with fewer than 2 Projects and no Debt, who can
  afford it. Several players can own the same Project, and each gets its ability. Buying one
  gains no card. *Projects.*
- **Abilities at the start of the turn from different Projects resolve in the order the player
  chooses** (Fair and Barracks). *Triggered abilities.*
- **Cathedral's trash isn't optional; Piazza's play isn't either**, and Piazza's card uses no
  Action. A card Piazza reveals that isn't an Action stays on the deck. *Cathedral; Piazza.*
- **Pageant is asked once a Buy phase, and only with $1 left to pay.** *Pageant.*
- **Exploration counts every card gained in the Buy phase, bought or not**; buying a Project or an
  Event gains nothing, so it still pays. With several Buy phases, each counts its own. *Exploration
  (2022).*
- **Sinister Plot's tokens are each player's own**; removing none draws nothing. *Sinister Plot.*
- **Academy, Guildhall and Road Network work on anyone's turn**; Road Network only for other
  players' Victory gains. *Academy; Guildhall; Road Network.*
- **Sewers triggers once for each card trashed, and not for its own trash**; a card trashed with it
  can still set off other when-trash abilities. It can be declined. *Sewers.*
- **Canal lowers costs during its owner's turns only**, and not Projects' or Events' costs, which
  nothing changes. *Canal.*
- **Citadel replays the first Action card its owner plays on their turn, after it's played**, as
  Throne Room would: a throne-room played first is replayed, but not the cards it plays, and a card
  played first that has moved since (a Mining Village it trashed) is replayed where it is, so it
  can't trash itself again. What counts is the first play of the turn, so with Citadel bought after
  playing an Action, none is replayed; and nothing is on another player's turn. *Citadel (2022).*
- **Innovation works once a turn, on its owner's turn only, for any Action card gained**: declined,
  it's still there for the next one, and a Treasure doesn't use it up. It's used before the card is
  played, so what that card gains isn't played. *Innovation (2022).*
- **Star Chart picks one of the cards being shuffled to go on top**, or none, both when the
  discard pile is shuffled to draw and when the deck itself is (Inn). Only its owner's shuffles ask.
  The engine shuffles only an empty deck, so the chosen card comes right after what the deck had
  left, as the rules say. *Star Chart.*
- **Capitalism makes Action cards with "+$" in their text also Treasures, during its owner's turns
  only**, Teacher included; a test checks its list against the encyclopedia's text. They can then be
  played in the Buy phase, with no Action used. *Capitalism.*
- **Fleet: once the game would end, each player with Fleet has one more turn, in turn order from the
  next player**, and then the game ends whatever the piles say. Extra turns already due (Outpost)
  are taken first; one set up in the extra round's last turn isn't. Turns in the extra round don't
  count for ties. *Fleet; Game end.*
- **Projects are dealt with the other landscapes, 2 at most in all**, and `--projects` limits them as
  `--events` does Events; with no Projects to deal, a seed deals what it did. *Setup (Renaissance).*

### Promos

#### Governor
*Rules: Governor.* `PromosTest`.

- **Each option is for everyone, you first and then the others in turn order**: +3 Cards and +1
  Card, a Gold and a Silver, or a trash for a card costing exactly $2 or $1 more. With the last,
  each player may decline, and chooses after the players before them have done theirs.

#### Prince
*Rules: Prince (2022); Play a card while leaving it; Play a card at the start of your turn;
Duration cards: Later abilities stopping.* `PromosTest`.

- **Prince sets aside only an Action costing up to $4 that isn't a Duration or a Command**, and
  asks nothing with none in hand; it may set aside nothing, and then leaves play in Clean-up.
- **The card is played at the start of each of your turns, leaving it set aside**: it never enters
  play, so it can't move itself (Mining Village isn't offered its trash). Prince stays in play as
  long as the card is set aside.
- **Throne Room and Prince set aside two cards**, each played every turn, and the Throne Room stays
  in play with Prince.
- **A Throne Room set aside on Prince that plays another Prince**: that Prince's first play sets up
  a card played from that turn on, as a Prince played at the start of the turn plays its card then
  too. The replay's ability, its Throne Room never in play, works that turn only, so its card is
  played that turn and never again. Prince's own entry says that card is never played at all; the
  engine follows the general rules ("Later abilities stopping": they still happen this turn).

### What each player sees
*Rules: Locations in the game: Open information to all players; Open information to you only;
Discarding cards.* Which card moved, by player (`Sight`; `SightTest`), and how the log words
it (the Python client's `test_events.py`).

- **A player sees which card moved if they could see it where it was or where it went**: a zone
  open to everyone (the Supply, the trash, play, mats, cards set aside face up or revealed), or
  one of their own only they see (the hand, cards set aside face down, cards they look at). A
  deck is seen by nobody, its owner included. So a gained card is seen by all, a drawn one by
  the player drawing it, and a card put from the hand onto the deck (Artisan) by its owner only.
- **A discard pile shows only its top card.** One card discarded alone is seen by everyone. Of
  several discarded at once, everyone sees the last, which lands on top, and only their owner
  the rest, unless they came from play: "Bob discards an Estate and 1 other card" for Militia
  (Discarding cards, § III: they needn't be shown, but the pile is face up). The last is the last
  that actually moves: one lost track of stays where it is. A card taken off the top of a discard pile was seen (Watchtower putting a
  just-gained card onto the deck); one taken from under it wasn't. A whole deck put into the
  discard pile (Chancellor) is seen by nobody, and is one line in the log.
- **Cards set aside are face up unless a card says otherwise** (Library: everyone sees them);
  Haven's and Native Village's are face down.
- **Pearl Diver**: everyone sees that the bottom card was looked at and where it went, only its
  owner which card it was.
- **Passed cards (Masquerade)** are seen by the two players involved, nobody else.
- **A turn's changes to what each player has** (`TurnEnded`, the turn's summary) are a diff of
  the turn's start and end, so a Fortress trashed and back in hand isn't in it; a card passed by
  Masquerade between two other players is counted, with who passed it to whom, not named.
- **Possession**: the controlling player sees whatever the player whose turn it is sees, for
  that turn only (Possession's entry).
- **Someone watching** (the log with no viewer, the bots' demo) sees only what's open to everyone.
- **A draw is seen by the player drawing**: "You draw Copper, Silver"; everyone else sees how
  many, "Bob draws 2 cards". Clean-up's draw of the next hand isn't logged, nor Clean-up's
  discards: every turn does them.
- **Cards looked at from the top of a deck are seen by the one looking** (Catacombs, Sentry):
  "You look at Copper, Silver"; everyone else sees how many, "Bob looks at the top 2 cards of
  their deck". A shuffle partway comes first, and the cards are still one line.
- **Choosing among a card's options is seen by everyone** ("Bob chooses: +1 Card and +$1",
  Pawn; `GameEvent.OptionsChosen`), since the choice is made openly. But not whether to respond
  to something (choosing none would give away a Reaction in hand), and not a choice whose result
  the log already shows in plainer words: a plain yes or no (Chancellor), or Jester's "who gains
  a copy", which the gain right after says.

## Expected

Not handled yet. Each will need care when the cards that cause it arrive.

### Triggers
*Rules: Advanced timing rules: More concurrent abilities can trigger; Common effects: Triggered
ability. Design notes: IDEAS.md, "Trigger windows".*

- **A card that enters play while something is being resolved can trigger on it.** Gain a
  Livery or Duplicate and play it with Innovation: it triggers on its own gain. Gain-and-play a
  Goons on when-buy: it triggers on that buy. Border Village gaining a Cargo Ship played via
  Innovation: the Border Village can go on the Cargo Ship.
- **Triggers use the facts of the actual occurrence** (Livery checks the cost when the card was
  gained), but **"when X, if Y" checks Y when resolving** (Basilica, Wine Merchant…).
- **Merchant played during a Silver's after-play abilities** should still trigger on that Silver.
  It should now (the window asks again after each response), but no card can set that up yet.
- **If resolving one ability triggers another, the new one resolves first**, before the first
  continues (Graverobber trashing a Cultist: draw from Cultist, then Graverobber gains).
- **A once-only ability is used up as soon as it triggers**, not when it resolves: "the next time
  you gain a card" (Charm) answers the gain that set it off, and a gain made while it waits, by
  another ability resolving first (another Charm), doesn't set it off again. (`EmpiresTest`, two
  Charms.)

### Gaining, trashing, discarding
- **In Clean-up the player chooses the order cards leave play**, since it can matter for
  when-discard abilities (Alchemist, Herbalist). Today they go in the order they're in play,
  without asking; ask only when a card's ability could care, or every turn gets a question.
  *Clean-up phase.*
- **Sewers trashes one card at a time**, not at once, so it'll use `trash` for each card, not
  `trashAll`, as Remake and Monastery (handled) do. *Triggered ability.*
- **Under Possession, a card gained to its gainer's hand (Den of Sin, Night Watchman)** goes to the
  possessing player's hand, as a Villa does: the engine gives them the gain. The rules' "cards are
  always gained to the discard pile" during Possession could be read either way; untested.
- **"Instead" gains replace the gain; exchanges come after it** (the "Blue Dog" question).
  First-edition Trader and Possession are *when-would-gain*: the original card is never gained,
  so Ironworks, Replace and "if you do" get nothing, not even for the substitute. (Possession's
  is handled, as a one-off at the start of `gain` that checks for a controller; Trader will
  need a when-would-gain window.) Current Trader
  and Changeling (both handled) *exchange* a card already gained: Ironworks counts the original (checking its
  types back in the Supply), and the Silver or Changeling wasn't gained at all. *Trader (1V);
  Trader; Possession; Exchanging.* So `gain` returning `null` must mean "didn't gain", and a
  when-would-gain window has to run before the card moves.
- **Several gains from one effect happen one by one**, with when-gain abilities after each.
- **Cards gained to your hand or deck go there directly**, before any when-gain abilities.

### Playing cards in odd ways
- **Captain and Prince** also play cards they leave where they are (see Band of Misfits and
  Necromancer under Handled); they need Durations first.
- **Necromancer playing a throne-room that plays a Duration**: the Duration's later play from the
  throne-room should stop after this turn (*Necromancer 4*). Untested.
- **Durations still to come:** "the next time" Durations (Cage, Search), discarded the same turn
  if they trigger then.
- **Prince** sets the card aside and plays it each turn.
- **Outpost played on another player's turn** gives the extra turn after theirs, and *that*
  turn's Clean-up draws 3. Today its `drawInCleanUp` lasts only the turn it's played in, and
  changes only its owner's Clean-up.

### Extra turns
- **The tie-breaker doesn't count extra turns.** `TurnStarted.extra` records them; the console's
  end-of-game text (`winnersOf` in `GameResult.kt`) uses them: equal scores go to whoever took
  fewer turns, and players still tied share the win. (`GameResultTest` covers a plain win; the
  tie-breaker itself is untested.)
- **Several players' after-turn abilities** (Possession) resolve starting with the player who
  last had a turn, which may not be the one whose regular turn it was.
- **Possession and Outpost in one turn**: Outpost's extra turn comes first, then the Possession.
  Untested; it depends on the order of after-turn abilities.
- **A bot possessing someone plays their turn as if for them**: it gets the possessed player's
  decisions and judges them by that player's deck. It should trash their good cards, play their
  junk and buy what it wants itself. Balanced avoids buying Possession for now.

### Costs and values
- **Costs are clamped to $0 once, after all changes apply.** Revisit if anything raises a cost
  after a reduction.
- **Changes that come from where a card is, not from a play** (first-edition Highway while in
  play) would be `whileInPlay { reduceCosts(1) }`: the game reads modifiers from every ability in
  effect, the cards in play's included (`Game.abilitiesInEffect`). No card does this yet, so it
  has no test. Changes a play sets up can already last any lifetime
  (`untilNextTurn { reduceCosts(…) }`).
- **A card whose cost changes after it's gained** (Fisherman, Destrier) still triggers by its
  cost at the time of the gain.

### Choosing between copies
- **Which copy of a card is chosen can matter**, but the console groups copies by name and takes
  the first. Copies can differ: one is tracked by an ability and the other isn't (a Duration
  played on a different turn, a card a Throne Room played), set-aside cards wait for different
  abilities (two Havens), Outposts in play give different turns, and some are known to other
  players while others aren't. The engine and bots already choose instances; the console and
  later clients will need a way to tell copies apart where it matters. Something to revisit.

### Information
- **Secret Passage's position is public**, but the game log doesn't show it.
- **How many cards are in a deck is open only to its owner**, and a hand's size to everyone: for
  the view of the table a remote player gets (IDEAS.md, "Remote play"). See "What each player
  sees" above for the cards themselves.
