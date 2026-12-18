# Recommended Kingdoms

The Dominion Strategy Wiki's [Recommended Kingdoms](https://wiki.dominionstrategy.com/index.php/Recommended_Kingdoms),
each as the command that sets it up exactly. Made by `tools/recommended_kingdoms.py` from the wiki's pages (saved in
`resources/recommended`): don't edit this file, run that again. A test (`RecommendedKingdomsTest`) checks that
every command here sets up the kingdom it names.

## Running one

Each block is the arguments of a game: put one after `play` in the console that `console.bat` opens, which plays
it against the balanced bot, as `play --exact --cards ...`.

- `host 2 Alice --exact --cards ...` is the same for a game with another person; `new -e -c ...` creates one on a
  hub (`dominion hub`), where `--exact` is `-e`, `--cards` is `-c`, and `--setup` and `--shelters` are as here.
- `--exact` means nothing is left to chance: the 10 cards are the ones named, with Young Witch's Bane, Ferryman's
  pile, Obelisk's pile and Druid's 3 Boons named by `--setup`. Only the Events and Landmarks named are used (they're among
  the `--cards`), and Colonies and Shelters only where the recommendation has them.
- A kingdom of 1st edition cards no longer printed (Thief, Spy, Great Hall...) is here too, under its edition.
- 277 kingdoms can be played now. 158 more are recommended with cards of sets the game doesn't have yet:
  they're listed at the end, with what each is missing.

## Dominion 1E alone

### Big Money

```
--exact --cards Adventurer Bureaucrat Chancellor Chapel Feast Laboratory Market Mine Moneylender ThroneRoom
```

- Second Edition Changes: name – "Silver & Gold" out – Adventurer, Chancellor, Feast, Market; in – Bandit, Harbinger, Merchant, Vassal

### First Game

```
--exact --cards Cellar Market Militia Mine Moat Remodel Smithy Village Woodcutter Workshop
```

- Second Edition Changes: out – Woodcutter; in – Merchant

### Interaction

```
--exact --cards Bureaucrat Chancellor CouncilRoom Festival Library Militia Moat Spy Thief Village
```

- This kingdom was completely removed in Dominion 2E.

### Size Distortion

```
--exact --cards Cellar Chapel Feast Gardens Laboratory Thief Village Witch Woodcutter Workshop
```

- Second Edition Changes: out – Cellar, Feast, Laboratory, Thief, Village, Woodcutter; in – Artisan, Bandit, Bureaucrat, Festival, Sentry, Throne Room

### Village Square

```
--exact --cards Bureaucrat Cellar Festival Library Market Remodel Smithy ThroneRoom Village Woodcutter
```

- This kingdom was completely removed in Dominion 2E.

## Dominion alone

### Deck Top

```
--exact --cards Artisan Bureaucrat CouncilRoom Festival Harbinger Laboratory Moneylender Sentry Vassal Village
```

### First Game

```
--exact --cards Cellar Market Merchant Militia Mine Moat Remodel Smithy Village Workshop
```

### Improvements

```
--exact --cards Artisan Cellar Market Merchant Mine Moat Moneylender Poacher Remodel Witch
```

### Silver & Gold

```
--exact --cards Bandit Bureaucrat Chapel Harbinger Laboratory Merchant Mine Moneylender ThroneRoom Vassal
```

### Size Distortion

```
--exact --cards Artisan Bandit Bureaucrat Chapel Festival Gardens Sentry ThroneRoom Witch Workshop
```

### Sleight of Hand

```
--exact --cards Cellar CouncilRoom Festival Gardens Harbinger Library Militia Poacher Smithy ThroneRoom
```

## Dominion & Intrigue

### Deconstruction

```
--exact --cards Bandit Mine Remodel ThroneRoom Village Diplomat Farm Lurker Replace Swindler
```

### Grand Scheme

```
--exact --cards Artisan CouncilRoom Market Militia Workshop Bridge Mill MiningVillage Patrol ShantyTown
```

### Underlings

```
--exact --cards Cellar Festival Library Sentry Vassal Courtier Diplomat Minion Nobles Pawn
```

## Dominion 1E & Intrigue 1E

### Deconstruction

```
--exact --cards Remodel Spy Thief ThroneRoom Bridge MiningVillage Saboteur SecretChamber Swindler Torturer
```

- This kingdom was replaced in Dominion/Intrigue 2E. The new kingdom with the same name has only Remodel, Swindler, and Throne Room in common.

### Hand Madness

```
--exact --cards Bureaucrat Chancellor CouncilRoom Militia Mine Workshop Courtyard Minion Nobles Steward
```

- This kingdom was completely removed in Dominion/Intrigue 2E.

### Hand Madness

```
--exact --cards Courtyard Minion Nobles Steward Torturer Bureaucrat Chancellor CouncilRoom Militia Mine
```

- This kingdom was completely removed in Dominion/Intrigue 2E.

### Underlings

```
--exact --cards Cellar Festival Library Witch Baron Masquerade Minion Nobles Pawn Steward
```

- Second Edition Changes: out – Baron, Masquerade, Steward, Witch; in – Courtier, Diplomat, Sentry, Vassal

## Dominion 2E & Seaside 1E

### Give and Take

```
--exact --cards Library Market Moneylender Witch Ambassador FishingVillage Haven Island Salvager Smugglers
```

- This kingdom was unchanged between Dominion 1E and 2E.
- This kingdom was completely removed in Seaside 2E.

### Reach for Tomorrow

```
--exact --cards Artisan Cellar CouncilRoom Vassal Village Cutpurse GhostShip Lookout SeaHag TreasureMap
```

- Seaside Second Edition Changes: out – Ghost Ship, Sea Hag; in – Monkey, Sea Witch
- Second Edition Changes: out – Ghost Ship, Sea Hag; in – Monkey, Sea Witch

### Repetition

```
--exact --cards Festival Harbinger Militia Workshop Caravan Explorer Outpost PearlDiver PirateShip Treasury
```

- Seaside Second Edition Changes: out – Explorer, Pearl Diver, Pirate Ship; in – Pirate, Remodel, Sea Chart
- Second Edition Changes: out – Explorer, Pearl Diver, Pirate Ship; in – Pirate, Remodel, Sea Chart

## Dominion & Seaside

### Reach for Tomorrow

```
--exact --cards Artisan Cellar CouncilRoom Vassal Village Cutpurse Lookout Monkey SeaWitch TreasureMap
```

### Repetition

```
--exact --cards Festival Harbinger Militia Remodel Workshop Caravan Outpost Pirate SeaChart Treasury
```

## Dominion 1E & Seaside 1E

### Reach for Tomorrow

```
--exact --cards Adventurer Cellar CouncilRoom Spy Village Cutpurse GhostShip Lookout SeaHag TreasureMap
```

- Second Edition Changes: out – Adventurer, Spy; in – Artisan, Vassal
- Dominion Second Edition Changes: out – Adventurer, Spy; in – Artisan, Vassal

### Repetition

```
--exact --cards Chancellor Festival Militia Workshop Caravan Explorer Outpost PearlDiver PirateShip Treasury
```

- Second Edition Changes: out – Chancellor; in – Harbinger
- Dominion Second Edition Changes: out – Chancellor; in – Harbinger

## Dominion & Alchemy

### Chemistry Lesson

```
--exact --cards Alchemist Golem PhilosophersStone University Bureaucrat Market Moat Remodel Vassal Witch
```

### Forbidden Arts

```
--exact --cards Apprentice Familiar Possession University Bandit Cellar CouncilRoom Gardens Laboratory ThroneRoom
```

### Potion Mixers

```
--exact --cards Alchemist Apothecary Golem Herbalist Transmute Cellar Festival Militia Poacher Smithy
```

## Dominion 1E & Alchemy

### Chemistry Lesson

```
--exact --cards Alchemist Golem PhilosophersStone University Bureaucrat Market Moat Remodel Witch Woodcutter
```

- Dominion Second Edition Changes: out – Woodcutter; in – Vassal
- Second Edition Changes: out – Woodcutter; in – Vassal

### Forbidden Arts

```
--exact --cards Apprentice Familiar Possession University Cellar CouncilRoom Gardens Laboratory Thief ThroneRoom
```

- Dominion Second Edition Changes: out – Thief; in – Bandit
- Second Edition Changes: out – Thief; in – Bandit

### Potion Mixers

```
--exact --cards Alchemist Apothecary Golem Herbalist Transmute Cellar Chancellor Festival Militia Smithy
```

- Dominion Second Edition Changes: out – Chancellor; in – Poacher
- Second Edition Changes: out – Chancellor; in – Poacher

## Dominion & Prosperity

### Biggest Money

```
--exact --cards Artisan Harbinger Laboratory Mine Moneylender Bank CrystalBall GrandMarket Mint Tiara --colonies
```

### The King's Army

```
--exact --cards Bureaucrat CouncilRoom Merchant Moat Village Collection Expand KingsCourt Rabble Vault --colonies
```

## Dominion 1E & Prosperity 1E

### Biggest Money

```
--exact --cards Adventurer Laboratory Mine Moneylender Spy Bank GrandMarket Mint RoyalSeal Venture --colonies
```

- Second Edition Changes: out – Adventurer, Spy; in – Artisan, Harbinger
- Dominion Second Edition Changes: out – Adventurer, Spy; in – Artisan, Harbinger

### The Good Life

```
--exact --cards Bureaucrat Cellar Chancellor Gardens Village Contraband CountingHouse Hoard Monument Mountebank --colonies
```

- Second Edition Changes: out – Chancellor; in – Artisan
- Dominion Second Edition Changes: out – Chancellor; in – Artisan

### The King's Army

```
--exact --cards Bureaucrat CouncilRoom Moat Spy Village Expand Goons KingsCourt Rabble Vault --colonies
```

- Second Edition Changes: out – Spy; in – Merchant
- Dominion Second Edition Changes: out – Spy; in – Merchant

## Dominion 2E & Prosperity 1E

### Biggest Money

```
--exact --cards Artisan Harbinger Laboratory Mine Moneylender Bank GrandMarket Mint RoyalSeal Venture --colonies
```

- Prosperity Second Edition Changes: out – Royal Seal, Venture; in – Crystal Ball, Tiara
- Second Edition Changes: out – Royal Seal, Venture; in – Crystal Ball, Tiara

### The Good Life

```
--exact --cards Artisan Bureaucrat Cellar Gardens Village Contraband CountingHouse Hoard Monument Mountebank --colonies
```

- This kingdom was completely removed in Prosperity 2E.

### The King's Army

```
--exact --cards Bureaucrat CouncilRoom Merchant Moat Village Expand Goons KingsCourt Rabble Vault --colonies
```

- Prosperity Second Edition Changes: out – Goons; in – Collection
- Second Edition Changes: out – Goons; in – Collection

## Dominion 2E & Cornucopia & Guilds 1E

### Arts and Crafts

```
--exact --cards Advisor Baker Journeyman MerchantGuild Stonemason Cellar Festival Laboratory Moneylender Workshop
```

- This kingdom was unchanged between Dominion 1E and 2E.
- This kingdom was completely removed in Cornucopia & Guilds 2E.

### Bad Omens

```
--exact --cards FortuneTeller Hamlet HornofPlenty Jester Remake Bureaucrat Laboratory Merchant Poacher ThroneRoom
```

- This kingdom was completely removed in Cornucopia & Guilds 2E.

### Bounty of the Hunt

```
--exact --cards Harvest HornofPlenty HuntingParty Menagerie Tournament Cellar Festival Militia Moneylender Smithy
```

- This kingdom was unchanged between Dominion 1E and 2E.
- Second Edition Changes: out – Harvest, Tournament; in – Farrier, Ferryman, Joust
- Cornucopia & Guilds Second Edition Changes: out – Harvest, Tournament; in – Farrier, Ferryman, Joust

### Clean Living

```
--exact --cards Baker Butcher CandlestickMaker Doctor Soothsayer Bandit Gardens Militia Moneylender Village
```

- This kingdom was completely removed in Cornucopia & Guilds 2E.

### Gilding the Lily

```
--exact --cards CandlestickMaker Herald Masterpiece Plaza Taxman Library Market Merchant Remodel Sentry
```

- Second Edition Changes: out – Herald, Masterpiece, Taxman; in – Footpad, Remake, Vassal, Young Witch
- Cornucopia & Guilds Second Edition Changes: out – Herald, Masterpiece, Taxman; in – Footpad, Remake, Young Witch

### The Jester's Workshop

```
--exact --cards Fairgrounds FarmingVillage HorseTraders Jester YoungWitch Artisan Laboratory Market Remodel Workshop --setup Bane:Merchant
```

- This kingdom was completely removed in Cornucopia & Guilds 2E.

## Dominion 1E & Cornucopia & Guilds 1E

### Bad Omens

```
--exact --cards FortuneTeller Hamlet HornofPlenty Jester Remake Adventurer Bureaucrat Laboratory Spy ThroneRoom
```

- Dominion Second Edition Changes: out – Adventurer, Spy; in – Merchant, Poacher
- Second Edition Changes: out – Adventurer, Spy; in – Merchant, Poacher

### Clean Living

```
--exact --cards Baker Butcher CandlestickMaker Doctor Soothsayer Gardens Militia Moneylender Thief Village
```

- Dominion Second Edition Changes: out – Thief; in – Bandit
- Second Edition Changes: out – Thief; in – Bandit

### Gilding the Lily

```
--exact --cards CandlestickMaker Herald Masterpiece Plaza Taxman Adventurer Chancellor Library Market Remodel
```

- Dominion Second Edition Changes: out – Adventurer, Chancellor; in – Merchant, Sentry
- Second Edition Changes: out – Adventurer, Chancellor; in – Merchant, Sentry

### The Jester's Workshop

```
--exact --cards Fairgrounds FarmingVillage HorseTraders Jester YoungWitch Feast Laboratory Market Remodel Workshop --setup Bane:Chancellor
```

- Dominion Second Edition Changes: out – Chancellor, Feast; in – Artisan, Merchant
- Second Edition Changes: out – Chancellor, Feast; in – Artisan, Merchant

## Dominion & Cornucopia & Guilds

### Gilding the Lily

```
--exact --cards CandlestickMaker Footpad Plaza Remake YoungWitch Library Market Merchant Remodel Sentry --setup Bane:Vassal
```

## Dominion & Hinterlands

### Adventures Abroad

```
--exact --cards Festival Laboratory Remodel Sentry Vassal Crossroads FoolsGold GuardDog Souk WitchsHut
```

### Happy Trails

```
--exact --cards Cellar Library Moneylender ThroneRoom Workshop Berserker Highway Nomads Oasis Trail
```

## Dominion 1E & Hinterlands 1E

### Adventures Abroad

```
--exact --cards Adventurer Chancellor Festival Laboratory Remodel Crossroads Farmland FoolsGold Oracle SpiceMerchant
```

- Second Edition Changes: out – Adventurer, Chancellor; in – Sentry, Vassal
- Dominion Second Edition Changes: out – Adventurer, Chancellor; in – Sentry, Vasal

## Dominion 2E & Hinterlands 1E

### Adventures Abroad

```
--exact --cards Festival Laboratory Remodel Sentry Vassal Crossroads Farmland FoolsGold Oracle SpiceMerchant
```

- Hinterlands Second Edition Changes: out – Farmland, Oracle, Spice Merchant; in – Guard Dog, Souk, Witch's Hut
- Second Edition Changes: out – Farmland, Oracle, Spice Merchant; in – Guard Dog, Souk, Witch's Hut

### Highway Robbery

```
--exact --cards Cellar Library Moneylender ThroneRoom Workshop Highway Inn Margrave NobleBrigand Oasis
```

- This kingdom was unchanged between Dominion 1E and 2E.
- Hinterlands Second Edition Changes: name – "Happy Trails" out – Inn, Margrave, Noble Brigand; in – Berserker, Nomads, Trail
- Second Edition Changes: name – "Happy Trails" out – Inn, Margrave, Noble Brigand; in – Berserker, Nomads, Trail

## Dominion 1E & Dark Ages

### Chivalry and Revelry

```
--exact --cards Altar Knights Rats Scavenger Squire Festival Gardens Laboratory Library Remodel --shelters
```

- This kingdom was unchanged between Dominion 1E and 2E.

### High and Low

```
--exact --cards Hermit HuntingGrounds Mystic PoorHouse WanderingMinstrel Cellar Moneylender ThroneRoom Witch Workshop --shelters
```

- This kingdom was unchanged between Dominion 1E and 2E.

## Dominion & Adventures

### Level Up

```
--exact --cards Dungeon Gear Guide LostCity Miser Market Merchant Militia ThroneRoom Workshop Training
```

### Son of Size Distortion

```
--exact --cards Amulet Duplicate Giant Messenger TreasureTrove Bandit Bureaucrat Gardens Moneylender Witch Bonfire Raid
```

## Dominion 1E & Adventures

### Level Up

```
--exact --cards Dungeon Gear Guide LostCity Miser Market Militia Spy ThroneRoom Workshop Training
```

- Dominion Second Edition Changes: out – Spy; in – Merchant
- Second Edition Changes: out – Spy; in – Merchant

### Son of Size Distortion

```
--exact --cards Amulet Duplicate Giant Messenger TreasureTrove Bureaucrat Gardens Moneylender Thief Witch Bonfire Raid
```

- Dominion Second Edition Changes: out – Thief; in – Bandit
- Second Edition Changes: out – Thief; in – Bandit

## Dominion & Empires

### Everything in Moderation

```
--exact --cards Cellar Library Remodel Village Workshop Enchantress Forum Legionary Overlord Temple Windfall Orchard
```

### Silver Bullets

```
--exact --cards Bureaucrat Gardens Laboratory Market Moneylender CatapultRocks Charm FarmersMarket Groundskeeper PatricianEmporium Conquest Aqueduct
```

## Dominion & Nocturne

### Idle Hands

```
--exact --cards Cellar Harbinger Market Merchant Moneylender Bard Conclave CursedVillage DevilsWorkshop TragicHero
```

### Night Shift

```
--exact --cards Bandit Gardens Mine Poacher Smithy Druid Exorcist GhostTown Idol NightWatchman --setup Druid:TheEarthsGift,TheFlamesGift,TheForestsGift
```

## Intrigue alone

### Best Wishes

```
--exact --cards Baron Conspirator Courtyard Diplomat Duke SecretPassage ShantyTown Torturer Upgrade WishingWell
```

### The Plot Thickens

```
--exact --cards Conspirator Ironworks Lurker MiningVillage Pawn SecretPassage Steward Swindler Torturer TradingPost
```

### Victory Dance

```
--exact --cards Baron Courtier Duke Farm Ironworks Masquerade Mill Nobles Patrol Replace
```

## Intrigue 1E alone

### Best Wishes

```
--exact --cards Coppersmith Courtyard Masquerade Scout ShantyTown Steward Torturer TradingPost Upgrade WishingWell
```

- Second Edition Changes: out – Coppersmith, Masquerade, Scout, Steward, Trading Post; in – Baron, Conspirator, Diplomat, Duke, Secret Passage

### The Plot Thickens

```
--exact --cards Conspirator Farm Ironworks Pawn Saboteur ShantyTown Steward Swindler TradingPost Tribute
```

- Second Edition Changes: out – Harem, Saboteur, Shanty Town, Tribute; in – Lurker, Mining Village, Secret Passage, Torturer

### Victory Dance

```
--exact --cards Baron Duke GreatHall Farm Ironworks Masquerade Nobles Pawn Scout Upgrade
```

- Second Edition Changes: out – Great Hall, Pawn, Scout, Upgrade; in – Courtier, Mill, Patrol, Replace

## Intrigue & Seaside

### A Star to Steer By

```
--exact --cards Courtier Diplomat SecretPassage Swindler WishingWell Bazaar Lookout Monkey TidePools TreasureMap
```

### Shore Patrol

```
--exact --cards Patrol Pawn Replace ShantyTown TradingPost Cutpurse Island Lighthouse SeaChart Wharf
```

## Intrigue 2E & Seaside 1E

### A Star to Steer By

```
--exact --cards Courtier Diplomat SecretPassage Swindler WishingWell GhostShip Haven Lookout Outpost TreasureMap
```

- Seaside Second Edition Changes: out – Ghost Ship, Haven, Outpost; in – Bazaar, Monkey, Tide Pools
- Second Edition Changes: out – Ghost Ship, Haven, Outpost; in – Bazaar, Monkey, Tide Pools

### Bridge Crossing

```
--exact --cards Bridge Conspirator Duke Lurker Nobles Embargo NativeVillage Salvager Smugglers Treasury
```

- This kingdom was completely removed in Seaside 2E.

### Shore Patrol

```
--exact --cards Patrol Pawn Replace ShantyTown TradingPost Cutpurse Island Lighthouse Warehouse Wharf
```

- Seaside Second Edition Changes: out – Warehouse; in – Sea Chart
- Second Edition Changes: out – Warehouse; in – Sea Chart

## Intrigue & Alchemy

### Pools, Tools, and Fools

```
--exact --cards Apothecary Apprentice Golem ScryingPool Baron Ironworks Lurker Nobles TradingPost WishingWell
```

### Secret Research

```
--exact --cards Familiar Herbalist PhilosophersStone University Bridge Masquerade Minion Nobles ShantyTown Torturer
```

- This kingdom was unchanged between Intrigue 1E and 2E.

### Servants

```
--exact --cards Golem Possession ScryingPool Transmute Vineyard Conspirator Mill Minion Pawn Steward
```

## Intrigue 1E & Alchemy

### Pools, Tools, and Fools

```
--exact --cards Apothecary Apprentice Golem ScryingPool Baron Coppersmith Ironworks Nobles TradingPost WishingWell
```

- Intrigue Second Edition Changes: out – Coppersmith; in – Lurker
- Second Edition Changes: out – Coppersmith; in – Lurker

### Servants

```
--exact --cards Golem Possession ScryingPool Transmute Vineyard Conspirator GreatHall Minion Pawn Steward
```

- Intrigue Second Edition Changes: out – Great Hall; in – Mill
- Second Edition Changes: out – Great Hall; in – Mill

## Intrigue 1E & Prosperity 1E

### All Along the Watchtower

```
--exact --cards Bridge GreatHall MiningVillage Pawn Torturer Hoard Talisman TradeRoute Vault Watchtower --colonies
```

- Second Edition Changes: out – Great Hall; in – Mill
- Intrigue Second Edition Changes: out – Great Hall; in – Mill

### Lucky Seven

```
--exact --cards Bridge Coppersmith Swindler Tribute WishingWell Bank Expand Forge KingsCourt Vault --colonies
```

- Second Edition Changes: out – Coppersmith, Tribute; in – Lurker, Patrol
- Intrigue Second Edition Changes: out – Coppersmith, Tribute; in – Lurker, Patrol

## Intrigue 2E & Prosperity 1E

### All Along the Watchtower

```
--exact --cards Bridge Mill MiningVillage Pawn Torturer Hoard Talisman TradeRoute Vault Watchtower --colonies
```

- This kingdom was completely removed in Prosperity 2E.

### Lucky Seven

```
--exact --cards Bridge Lurker Patrol Swindler WishingWell Bank Expand Forge KingsCourt Vault --colonies
```

- Prosperity Second Edition Changes: out – Bridge, Lurker, Swindler, Vault; in – Baron, Mining Village, Tiara, Upgrade
- Second Edition Changes: out – Bridge, Lurker, Swindler, Vault; in – Baron, Mining Village, Tiara, Upgrade

### Paths to Victory

```
--exact --cards Baron Farm Pawn ShantyTown Upgrade Bishop CountingHouse Goons Monument Peddler --colonies
```

- This kingdom was unchanged between Intrigue 1E and 2E.
- Prosperity Second Edition Changes: out – Counting House, Goons; in – Collection, Magnate
- Second Edition Changes: out – Counting House, Goons; in – Collection, Magnate

## Intrigue & Prosperity

### Lucky Seven

```
--exact --cards Baron MiningVillage Patrol Upgrade WishingWell Bank Expand Forge KingsCourt Tiara --colonies
```

### Paths to Victory

```
--exact --cards Baron Farm Pawn ShantyTown Upgrade Bishop Collection Magnate Monument Peddler --colonies
```

## Intrigue 1E & Cornucopia & Guilds 1E

### Decisions, Decisions

```
--exact --cards Butcher CandlestickMaker Masterpiece MerchantGuild Taxman Bridge Duke MiningVillage Pawn Upgrade
```

- This kingdom was completely removed in Intrigue 2E.

### Name that Card

```
--exact --cards Advisor Baker Doctor Masterpiece Plaza Courtyard Farm Nobles Tribute WishingWell
```

- Intrigue Second Edition Changes: out – Tribute; in – Replace
- Second Edition Changes: out – Tribute; in – Replace

### Small Victories

```
--exact --cards FortuneTeller Hamlet HuntingParty Remake Tournament Conspirator Duke GreatHall Farm Pawn
```

- This kingdom was completely removed in Intrigue 2E.

### The Spice of Life

```
--exact --cards Fairgrounds HornofPlenty Remake Tournament YoungWitch Coppersmith Courtyard GreatHall MiningVillage Tribute --setup Bane:WishingWell
```

- Intrigue Second Edition Changes: out – Coppersmith, Great Hall, Tribute; in – Courtier, Diplomat, Replace
- Second Edition Changes: out – Coppersmith, Great Hall, Tribute; in – Courtier, Diplomat, Replace

### Tricks of the Trade

```
--exact --cards Butcher Herald Journeyman Soothsayer Stonemason Conspirator Coppersmith GreatHall Masquerade Nobles
```

- Intrigue Second Edition Changes: out – Coppersmith, Great Hall; in – Mill, Secret Passage
- Second Edition Changes: out – Coppersmith, Great Hall; in – Mill, Secret Passage

## Intrigue 2E & Cornucopia & Guilds 1E

### Last Laughs

```
--exact --cards FarmingVillage Harvest HorseTraders HuntingParty Jester Minion Nobles Pawn Steward Swindler
```

- This kingdom was unchanged between Intrigue 1E and 2E.
- This kingdom was completely removed in Cornucopia & Guilds 2E.

### Name that Card

```
--exact --cards Advisor Baker Doctor Masterpiece Plaza Courtyard Farm Nobles Replace WishingWell
```

- This kingdom was completely removed in Cornucopia & Guilds 2E.

### The Spice of Life

```
--exact --cards Fairgrounds HornofPlenty Remake Tournament YoungWitch Courtier Courtyard Diplomat MiningVillage Replace --setup Bane:WishingWell
```

- Second Edition Changes: out – Tournament; in – Joust
- Cornucopia & Guilds Second Edition Changes: out – Tournament; in – Joust

### Tricks of the Trade

```
--exact --cards Butcher Herald Journeyman Soothsayer Stonemason Conspirator Masquerade Mill Nobles SecretPassage
```

- This kingdom was unchanged between Cornucopia & Guilds 1E and 2E.

## Intrigue & Cornucopia & Guilds

### The Spice of Life

```
--exact --cards Fairgrounds HornofPlenty Joust Remake YoungWitch Courtier Courtyard Diplomat MiningVillage Replace --setup Bane:WishingWell
```

## Intrigue & Hinterlands

### Money for Nothing

```
--exact --cards Cartographer JackofAllTrades Tunnel Weaver Wheelwright Patrol Pawn Replace ShantyTown Torturer
```

### The Duke's Ball

```
--exact --cards GuardDog Inn Scheme Trail Wheelwright Conspirator Duke Farm Masquerade Upgrade
```

## Intrigue 1E & Hinterlands 1E

### Money for Nothing

```
--exact --cards Cache Cartographer JackofAllTrades SilkRoad Tunnel Coppersmith GreatHall Pawn ShantyTown Torturer
```

- Intrigue Second Edition Changes: out – Coppersmith, Great Hall; in – Replace, Patrol
- Second Edition Changes: out – Coppersmith, Great Hall; in – Replace, Patrol

## Intrigue 2E & Hinterlands 1E

### Money for Nothing

```
--exact --cards Cache Cartographer JackofAllTrades SilkRoad Tunnel Patrol Pawn Replace ShantyTown Torturer
```

- Second Edition Changes: out – Cache, Silk Road; in – Weaver, Wheelwright
- Hinterlands Second Edition Changes: out – Cache, Silk Road; in – Weaver, Wheelwright

### The Duke's Ball

```
--exact --cards Duchess Haggler Inn NobleBrigand Scheme Conspirator Duke Farm Masquerade Upgrade
```

- This kingdom was unchanged between Intrigue 1E and 2E.
- Second Edition Changes: out – Duchess, Haggler, Noble Brigand; in – Guard Dog, Trail, Wheelwright
- Hinterlands Second Edition Changes: out – Duchess, Haggler, Noble Brigand; in – Guard Dog, Trail, Wheelwright

## Intrigue & Dark Ages

### Invasion

```
--exact --cards Beggar Marauder Rogue Squire Urchin Diplomat Farm Swindler Torturer Upgrade --shelters
```

### Prophecy

```
--exact --cards Armory Ironmonger Mystic Rebuild Vagrant Baron Conspirator Nobles SecretPassage WishingWell --shelters
```

## Intrigue 1E & Dark Ages

### Invasion

```
--exact --cards Beggar Marauder Rogue Squire Urchin Farm MiningVillage Swindler Torturer Upgrade --shelters
```

- Intrigue Second Edition Changes: out – Mining Village; in – Diplomat
- Second Edition Changes: out – Mining Village; in – Diplomat

### Prophecy

```
--exact --cards Armory Ironmonger Mystic Rebuild Vagrant Baron Conspirator GreatHall Nobles WishingWell --shelters
```

- Intrigue Second Edition Changes: out – Great Hall; in – Secret Passage
- Second Edition Changes: out – Great Hall; in – Secret Passage

## Intrigue 1E & Adventures

### Masters of Finance

```
--exact --cards Artificer DistantLands Gear Transmogrify WineMerchant Bridge Pawn ShantyTown Steward Upgrade Ball Borrow
```

- This kingdom was unchanged between Intrigue 1E and 2E.

### Royalty Factory

```
--exact --cards BridgeTroll Duplicate Page Raze RoyalCarriage Conspirator Farm Nobles SecretChamber Swindler Pilgrimage
```

- Intrigue Second Edition Changes: out – Secret Chamber; in – Courtier
- Second Edition Changes: out – Secret Chamber; in – Courtier

## Intrigue & Adventures

### Royalty Factory

```
--exact --cards BridgeTroll Duplicate Page Raze RoyalCarriage Conspirator Courtier Farm Nobles Swindler Pilgrimage
```

## Intrigue & Empires

### Buddy System

```
--exact --cards Archive Capital CatapultRocks Engineer Forum Masquerade MiningVillage Nobles Pawn TradingPost SalttheEarth WolfDen
```

### Delicious Torture

```
--exact --cards Castles Crown Enchantress Sacrifice SettlersBustlingVillage Baron Bridge Farm Ironworks Torturer Banquet Arena
```

## Intrigue & Nocturne

### Impending Doom

```
--exact --cards Courtier Lurker MiningVillage Swindler Upgrade Leprechaun Monastery Necromancer Tormentor Werewolf
```

### Shadowy Figures

```
--exact --cards Bridge Conspirator Mill Nobles SecretPassage Cobbler Conclave FaithfulHound Shepherd TragicHero
```

## Seaside alone

### Buried Treasure

```
--exact --cards Astrolabe Cutpurse FishingVillage Lighthouse Monkey Outpost Sailor SeaChart Tactician TreasureMap
```

### High Seas

```
--exact --cards Bazaar Blockade Caravan Corsair Haven Island Lookout Pirate Warehouse Wharf
```

## Seaside 1E alone

### Buried Treasure

```
--exact --cards Ambassador Cutpurse FishingVillage Lighthouse Outpost PearlDiver Tactician TreasureMap Warehouse Wharf
```

- Second Edition Changes: out – Ambassador, Pearl Diver, Warehouse, Wharf; in – Astrolabe, Monkey, Sailor, Sea Chart

### High Seas

```
--exact --cards Bazaar Caravan Embargo Explorer Haven Island Lookout PirateShip Smugglers Wharf
```

- Second Edition Changes: out – Embargo, Explorer, Pirate Ship; in – Blockade, Corsair, Pirate

### Shipwrecks

```
--exact --cards GhostShip MerchantShip NativeVillage Navigator PearlDiver Salvager SeaHag Smugglers Treasury Warehouse
```

- This kingdom was completely removed in Seaside 2E.

## Seaside 1E & Alchemy

### Forewarned

```
--exact --cards Apothecary Golem Possession ScryingPool Transmute Cutpurse Embargo GhostShip NativeVillage TreasureMap
```

- This kingdom was completely removed in Seaside 2E.

### Gummed Up

```
--exact --cards Apprentice Familiar Herbalist PhilosophersStone Vineyard Ambassador Haven SeaHag Smugglers Warehouse
```

- Seaside Second Edition Changes: out – Ambassador, Sea Hag, Smugglers; in – Sailor, Sea Chart, Sea Witch
- Second Edition Changes: out – Ambassador, Sea Hag, Smugglers; in – Sailor, Sea Chart, Sea Witch

## Seaside & Alchemy

### Gummed Up

```
--exact --cards Apprentice Familiar Herbalist PhilosophersStone Vineyard Haven Sailor SeaChart SeaWitch Warehouse
```

## Seaside 1E & Prosperity 1E

### Exploding Kingdom

```
--exact --cards Bishop City GrandMarket KingsCourt Quarry FishingVillage Lookout Outpost Tactician Wharf --colonies
```

- This kingdom was unchanged between Prosperity/Seaside 1E and 2E.

### Pirate Bay

```
--exact --cards Expand Hoard Mint TradeRoute Watchtower Bazaar Lighthouse PirateShip Smugglers Warehouse --colonies
```

- This kingdom was replaced in Prosperity/Seaside 2E. The new kingdom with the same name has only Mint and Watchtower in common.

## Seaside & Prosperity

### Pirate Bay

```
--exact --cards Charlatan Hoard Investment Magnate Mint Astrolabe Corsair Monkey NativeVillage Treasury --colonies
```

## Seaside & Cornucopia & Guilds

### Collecting

```
--exact --cards Fairgrounds Farmhands Farrier Footpad HuntingParty Blockade FishingVillage Monkey Smugglers TidePools
```

### Island Builder

```
--exact --cards Advisor Baker MerchantGuild Plaza Stonemason Island NativeVillage Salvager SeaChart Treasury
```

- This kingdom was unchanged between Cornucopia & Guilds 1E and 2E.

## Seaside 1E & Cornucopia & Guilds 1E

### Collector

```
--exact --cards Fairgrounds FarmingVillage FortuneTeller Harvest HuntingParty Embargo FishingVillage MerchantShip Navigator Smugglers
```

- Seaside Second Edition Changes: out – Embargo, Navigator; in – Blockade, Tide Pools
- Second Edition Changes: out – Embargo, Navigator; in – Blockade, Tide Pools

### Collider

```
--exact --cards HornofPlenty HorseTraders Jester Menagerie Tournament Lighthouse Salvager TreasureMap Treasury Warehouse
```

- This kingdom was completely removed in Seaside 2E.

### Ghosts & Taxes

```
--exact --cards Butcher CandlestickMaker Herald Soothsayer Taxman Cutpurse GhostShip Haven Outpost Smugglers
```

- This kingdom was completely removed in Seaside 2E.

### Island Builder

```
--exact --cards Baker Doctor MerchantGuild Plaza Stonemason Island NativeVillage Salvager Tactician Treasury
```

- Seaside Second Edition Changes: out – Doctor, Tactician; in – Advisor, Sea Chart
- Second Edition Changes: out – Doctor, Tactician; in – Advisor, Sea Chart

## Seaside 2E & Cornucopia & Guilds 1E

### Collector

```
--exact --cards Fairgrounds FarmingVillage FortuneTeller Harvest HuntingParty Blockade FishingVillage MerchantShip Smugglers TidePools
```

- Second Edition Changes: name – Collecting out – Farming Village, Fortune Teller, Harvest, Merchant Ship; in – Farmhands, Farrier, Footpad, Monkey
- Cornucopia & Guilds Second Edition Changes: name – Collecting out – Farming Village, Fortune Teller, Harvest, Merchant Ship; in – Farmhands, Farrier, Footpad, Monkey

## Seaside 1E & Hinterlands 1E

### Diplomacy

```
--exact --cards Embassy Farmland IllGottenGains NobleBrigand Trader Ambassador Bazaar Caravan Embargo Smugglers
```

- This kingdom was completely removed and replaced by Runners.
- This kingdom was completely removed in Seaside/Hinterlands 2E.

### Travelers

```
--exact --cards Cartographer Crossroads Farmland SilkRoad Stables Cutpurse Island Lookout MerchantShip Warehouse
```

- Second Edition Changes: out – Silk Road; in – Souk

## Seaside & Hinterlands

### Runners

```
--exact --cards Berserker Cauldron GuardDog Nomads Wheelwright Bazaar Blockade Caravan Smugglers Sailor
```

### Travelers

```
--exact --cards Cartographer Crossroads Farmland Souk Stables Cutpurse Island Lookout MerchantShip Warehouse
```

## Seaside & Dark Ages

### Peasants

```
--exact --cards Armory BandofMisfits Forager PoorHouse Vagrant FishingVillage Haven Island Lighthouse Warehouse --shelters
```

### Watery Graves

```
--exact --cards Count Graverobber Hermit Rats Scavenger Corsair NativeVillage Salvager TreasureMap Treasury --shelters
```

## Seaside 1E & Dark Ages

### Peasants

```
--exact --cards DeathCart Feodum PoorHouse Urchin Vagrant FishingVillage Haven Island Lighthouse Warehouse --shelters
```

- Seaside Second Edition Changes: out – Death Cart, Feodum, Urchin; in – Armory, Band of Misfits, Forager
- Second Edition Changes: out – Death Cart, Feodum, Urchin; in – Armory, Band of Misfits, Forager

### Watery Graves

```
--exact --cards Count Graverobber Hermit Scavenger Urchin NativeVillage PirateShip Salvager TreasureMap Treasury --shelters
```

- Seaside Second Edition Changes: out – Pirate Ship, Urchin; in – Corsair, Rats
- Second Edition Changes: out – Pirate Ship, Urchin; in – Corsair, Rats

## Seaside & Adventures

### Gifts and Mathoms

```
--exact --cards BridgeTroll CaravanGuard Hireling LostCity Messenger Blockade Haven Sailor Salvager Smugglers Expedition Quest
```

### Prince of Orange

```
--exact --cards Amulet Dungeon HauntedWoods Page SwampHag Astrolabe Caravan FishingVillage MerchantShip Sailor Mission
```

## Seaside 1E & Adventures

### Gifts and Mathoms

```
--exact --cards BridgeTroll CaravanGuard Hireling LostCity Messenger Ambassador Embargo Haven Salvager Smugglers Expedition Quest
```

- Seaside Second Edition Changes: out – Ambassador, Embargo; in – Blockade, Sailer
- Second Edition Changes: out – Ambassador, Embargo; in – Blockade, Sailer

### Prince of Orange

```
--exact --cards Amulet Dungeon HauntedWoods Page SwampHag Caravan FishingVillage MerchantShip Tactician TreasureMap Mission
```

- Seaside Second Edition Changes: out – Tactician, Treasure Map; in – Astrolabe, Sailor
- Second Edition Changes: out – Tactician, Treasure Map; in – Astrolabe, Sailor

## Seaside 1E & Empires

### Boxed In

```
--exact --cards Castles ChariotRace EncampmentPlunder Enchantress GladiatorFortune Salvager Smugglers Tactician Warehouse Wharf Tax Wall
```

- This kingdom was unchanged between Seaside 1E and 2E.

### King of the Sea

```
--exact --cards Archive FarmersMarket Overlord Temple WildHunt Explorer Haven NativeVillage PirateShip SeaHag Delve Fountain
```

- Seaside Second Edition Changes: out – Explorer, Pirate Ship, Sea Hag; in – Corsair, Pirate, Sea Witch
- Second Edition Changes: out – Explorer, Pirate Ship, Sea Hag; in – Corsair, Pirate, Sea Witch

## Seaside & Empires

### King of the Sea

```
--exact --cards Archive FarmersMarket Overlord Temple WildHunt Corsair Haven NativeVillage Pirate SeaWitch Delve Fountain
```

## Seaside & Nocturne

### Forbidden Isle

```
--exact --cards BlessedVillage Cemetery Idol Tracker TragicHero Bazaar Monkey Pirate Salvager TidePools
```

### The New Black

```
--exact --cards Cobbler DenofSin GhostTown Raider SecretCave Caravan Corsair MerchantShip Sailor Tactician
```

## Seaside 1E & Nocturne

### Forbidden Isle

```
--exact --cards BlessedVillage Cemetery Idol Tracker TragicHero FishingVillage GhostShip Lookout Salvager TreasureMap
```

- Seaside Second Edition Changes: out – Fishing Village, Ghost Ship, Lookout, Treasure Map; in – Bazaar, Monkey, Pirate, Tide Pools
- Second Edition Changes: out – Fishing Village, Ghost Ship, Lookout, Treasure Map; in – Bazaar, Monkey, Pirate, Tide Pools

### The New Black

```
--exact --cards Cobbler DenofSin GhostTown Raider SecretCave Caravan Haven MerchantShip Outpost Tactician
```

- Seaside Second Edition Changes: out – Haven, Outpost; in – Corsair, Sailor
- Second Edition Changes: out – Haven, Outpost; in – Corsair, Sailor

## Alchemy & Prosperity 1E

### Counting Contest

```
--exact --cards Apothecary Golem Herbalist PhilosophersStone Bank CountingHouse Goons Hoard Quarry Rabble --colonies
```

- This kingdom was completely removed in Prosperity 2E.

### Lower Learning

```
--exact --cards Apprentice Familiar University Vineyard Bishop Mint Peddler Talisman Vault WorkersVillage --colonies
```

- Prosperity Second Edition Changes: out – Talisman, Vault; in – Anvil, Charlatan
- Second Edition Changes: out – Talisman, Vault; in – Anvil, Charlatan

## Alchemy & Prosperity

### Lower Learning

```
--exact --cards Apprentice Familiar University Vineyard Anvil Bishop Charlatan Mint Peddler WorkersVillage --colonies
```

## Alchemy & Cornucopia & Guilds

### Clown College

```
--exact --cards Apothecary Familiar Golem University CandlestickMaker Carnival Herald Infirmary Jester Menagerie
```

## Alchemy & Cornucopia & Guilds 1E

### Clown College

```
--exact --cards Alchemist Familiar Golem PhilosophersStone University Jester Harvest HorseTraders Menagerie Remake
```

- Cornucopia & Guilds Second Edition Changes: out – Alchemist, Harvest, Horse Traders, Philosopher's Stone, Remake; in – Apothecary, Candlestick Maker, Carnival, Herald, Infirmary
- Second Edition Changes: out – Alchemist, Harvest, Horse Traders, Philosopher's Stone, Remake; in – Apothecary, Candlestick Maker, Carnival, Herald, Infirmary

### Illuminati

```
--exact --cards Apprentice Golem PhilosophersStone ScryingPool University Butcher Herald Masterpiece MerchantGuild Stonemason
```

- This kingdom was completely removed in Cornucopia & Guilds 2E.

### Tonics & Toxins

```
--exact --cards Alchemist Familiar Herbalist Transmute Vineyard Baker CandlestickMaker Doctor Plaza Soothsayer
```

- This kingdom was completely removed in Cornucopia & Guilds 2E.

### Wine & Dine

```
--exact --cards Apothecary Apprentice ScryingPool Transmute Vineyard Fairgrounds Hamlet HornofPlenty HuntingParty YoungWitch --setup Bane:Herbalist
```

- This kingdom was completely removed in Cornucopia & Guilds 2E.

## Alchemy & Hinterlands 1E

### Schemes and Dreams

```
--exact --cards Apothecary Apprentice Herbalist PhilosophersStone Transmute Duchess FoolsGold IllGottenGains JackofAllTrades Scheme
```

- This kingdom was completely removed in Hinterlands 2E.

### Wine Country

```
--exact --cards Apprentice Familiar Golem University Vineyard Crossroads Farmland Haggler Highway NomadCamp
```

- Hinterlands Second Edition Changes: out – Crossroads, Haggler, Nomad Camp; in – Guard Dog, Margrave, Nomads
- Second Edition Changes: out – Crossroads, Haggler, Nomad Camp; in – Guard Dog, Margrave, Nomads

## Alchemy & Hinterlands

### Wine Country

```
--exact --cards Apprentice Familiar Golem University Vineyard Farmland GuardDog Highway Margrave Nomads
```

## Alchemy & Dark Ages

### Infestations

```
--exact --cards Apprentice ScryingPool Transmute Vineyard Armory Cultist Feodum MarketSquare Rats WanderingMinstrel --shelters
```

### Lamentations

```
--exact --cards Apothecary Golem Herbalist University Beggar Catacombs Counterfeit Forager Ironmonger Pillage --shelters
```

## Alchemy & Adventures

### Cursecatchers

```
--exact --cards Amulet BridgeTroll CaravanGuard Peasant Ratcatcher Apothecary Familiar Golem Herbalist PhilosophersStone Save Trade
```

### Haste Potion

```
--exact --cards Magpie Messenger Port RoyalCarriage TreasureTrove Apprentice ScryingPool Transmute University Vineyard Plan
```

## Alchemy & Empires

### Collectors

```
--exact --cards Apothecary Apprentice Herbalist Transmute University CityQuarter Crown EncampmentPlunder Enchantress FarmersMarket Colonnade Museum
```

## Alchemy & Nocturne

### Nightmare Fuel

```
--exact --cards Alchemist Apprentice Transmute Vineyard Bard BlessedVillage Cemetery SacredGrove Skulk Tracker
```

## Prosperity alone

### Beginners

```
--exact --cards Bank Clerk CrystalBall Expand Magnate Monument Rabble Tiara Watchtower WorkersVillage --colonies
```

### Friendly Interactive

```
--exact --cards Bishop City Collection Forge Hoard Peddler Tiara Vault WarChest WorkersVillage --colonies
```

## Prosperity 1E alone

### Beginners

```
--exact --cards Bank CountingHouse Expand Goons Monument Rabble RoyalSeal Venture Watchtower WorkersVillage --colonies
```

- Second Edition Changes: out – Counting House, Goons, Royal Seal, Venture; in – Clerk, Crystal Ball, Magnate, Tiara

### Big Actions

```
--exact --cards City Expand GrandMarket KingsCourt Loan Mint Quarry Rabble Talisman Vault --colonies
```

- This kingdom was completely removed in Prosperity 2E.

### Friendly Interactive

```
--exact --cards Bishop City Contraband Forge Hoard Peddler RoyalSeal TradeRoute Vault WorkersVillage --colonies
```

- Second Edition Changes: out – Contraband, Royal Seal, Vault; in – Collection, Tiara, War Chest

## Prosperity & Cornucopia & Guilds

### Detours

```
--exact --cards Farmhands HornofPlenty Jester Joust Remake Clerk CrystalBall Forge Hoard Magnate --colonies
```

### Quarrymen

```
--exact --cards Baker Butcher CandlestickMaker MerchantGuild Soothsayer Charlatan City Expand GrandMarket Quarry --colonies
```

- This kingdom was unchanged between Cornucopia & Guilds 1E and 2E.

## Prosperity 1E & Cornucopia & Guilds 1E

### Detours

```
--exact --cards FarmingVillage HornofPlenty Jester Remake Tournament Hoard Peddler Rabble TradeRoute Venture --colonies
```

- Prosperity Second Edition Changes: out – Peddler, Rabble, Trade Route, Venture; in – Clerk, Crystal Ball, Forge, Magnate
- Second Edition Changes: out – Peddler, Rabble, Trade Route, Venture; in – Clerk, Crystal Ball, Forge, Magnate

### Metal & Meat

```
--exact --cards Butcher CandlestickMaker Plaza Stonemason Taxman Forge KingsCourt Monument Venture Watchtower --colonies
```

- This kingdom was completely removed in Prosperity 2E.

### Penny Pinching

```
--exact --cards Advisor Doctor Herald Journeyman MerchantGuild Bank CountingHouse Goons Peddler RoyalSeal --colonies
```

- This kingdom was completely removed in Prosperity 2E.

### Quarrymen

```
--exact --cards Baker MerchantGuild Soothsayer Stonemason Taxman City Expand GrandMarket Mountebank Quarry --colonies
```

- Prosperity Second Edition Changes: out – Mountebank, Stonemason, Taxman; in – Butcher, Candlestick Maker, Charlatan
- Second Edition Changes: out – Mountebank, Stonemason, Taxman; in – Butcher, Candlestick Maker, Charlatan

## Prosperity 2E & Cornucopia & Guilds 1E

### Detours

```
--exact --cards FarmingVillage HornofPlenty Jester Remake Tournament Clerk CrystalBall Forge Hoard Magnate --colonies
```

- Second Edition Changes: out – Farming Village, Tournament; in – Farmhands, Joust
- Cornucopia & Guilds Second Edition Changes: out – Farming Village, Tournament; in – Farmhands, Joust

## Prosperity & Hinterlands

### Instant Gratification

```
--exact --cards Berserker Cauldron Haggler Oasis Trail Bishop Expand Hoard Mint Watchtower --colonies
```

### Treasure Trove

```
--exact --cards Cauldron Develop FoolsGold GuardDog Inn Bank Clerk CrystalBall Monument Tiara --colonies
```

## Prosperity 1E & Hinterlands 1E

### Instant Gratification

```
--exact --cards Farmland Haggler IllGottenGains NobleBrigand Trader Bishop Expand Hoard Mint Watchtower
```

- Second Edition Changes: out – Farmland, Ill-Gotten Gains, Noble Brigand, Trader; in – Berserker, Cauldron, Oasis, Trail

### Instant Gratification

```
--exact --cards Bishop Expand Hoard Mint Watchtower Farmland Haggler IllGottenGains NobleBrigand Trader --colonies
```

- Second Edition Changes: out – Farmland, Ill-Gotten Gains, Noble Brigand, Trader; in – Berserker, Cauldron, Oasis, Trail

### Treasure Trove

```
--exact --cards Cache Develop FoolsGold IllGottenGains Mandarin Bank Monument RoyalSeal TradeRoute Venture
```

- Second Edition Changes: out – Cache, Ill-Gotten Gains, Noble Brigand, Royal Seal, Trade Route, Venture; in – Cauldron, Clerk, Crystal Ball, Guard Dog, Inn, Tiara

### Treasure Trove

```
--exact --cards Bank Monument RoyalSeal TradeRoute Venture Cache Develop FoolsGold IllGottenGains Mandarin --colonies
```

- Second Edition Changes: out – Cache, Ill-Gotten Gains, Mandarin, Royal Seal, Trade Route, Venture; in – Cauldron, Clerk, Crystal Ball, Guard Dog, Inn, Tiara

## Prosperity & Dark Ages

### Honor Among Thieves

```
--exact --cards BanditCamp Marauder Procession Rogue Squire Collection Forge Hoard Quarry Watchtower --colonies --shelters
```

### One Man's Trash

```
--exact --cards Counterfeit Forager MarketSquare Pillage Squire Anvil City CrystalBall Magnate WarChest --colonies --shelters
```

## Prosperity 1E & Dark Ages

### Honor Among Thieves

```
--exact --cards BanditCamp Procession Rebuild Rogue Squire Forge Hoard Peddler Quarry Watchtower --colonies --shelters
```

- Prosperity Second Edition Changes: out – Peddler, Rebuild; in – Collection, Marauder
- Second Edition Changes: out – Peddler, Rebuild; in – Collection, Marauder

### One Man's Trash

```
--exact --cards Counterfeit Forager Graverobber MarketSquare Rogue City GrandMarket Monument Talisman Venture --colonies --shelters
```

- Prosperity Second Edition Changes: out – Grand Market, Graverobber, Monument, Rouge, Talisman, Venture; in – Anvil, Crystal Ball, Magnate, Pillage, Squire, War Chest
- Second Edition Changes: out – Grand Market, Graverobber, Monument, Rouge, Talisman, Venture; in – Anvil, Crystal Ball, Magnate, Pillage, Squire, War Chest

## Prosperity & Adventures

### Last Will and Monument

```
--exact --cards CoinoftheRealm Dungeon Messenger Port Relic Bishop Collection Magnate Monument Vault Inheritance --colonies
```

### Think Big

```
--exact --cards DistantLands Giant Hireling Miser Storyteller Expand Hoard KingsCourt Peddler WarChest Ball Ferry --colonies
```

## Prosperity 1E & Adventures

### Last Will and Monument

```
--exact --cards CoinoftheRealm Dungeon Messenger Relic TreasureTrove Bishop CountingHouse Monument Rabble Vault Inheritance --colonies
```

- Prosperity Second Edition Changes: out – Counting House, Rabble, Treasure Trove; in – Collection, Magnate, Port
- Second Edition Changes: out – Counting House, Rabble, Treasure Trove; in – Collection, Magnate, Port

### Think Big

```
--exact --cards DistantLands Giant Hireling Miser Storyteller Contraband Expand Hoard KingsCourt Peddler Ball Ferry --colonies
```

- Prosperity Second Edition Changes: out – Contraband; in – War Chest
- Second Edition Changes: out – Contraband; in – War Chest

## Prosperity & Empires

### Big Time

```
--exact --cards Capital GladiatorFortune PatricianEmporium RoyalBlacksmith Villa Bank Forge GrandMarket Investment Tiara Dominate Obelisk --setup Obelisk:GladiatorFortune --colonies
```

- The recommendation doesn't say which pile Obelisk uses: Gladiator/Fortune is used here.

### Gilded Gates

```
--exact --cards ChariotRace CityQuarter EncampmentPlunder Groundskeeper WildHunt Anvil Collection Mint Peddler WarChest Basilica Palace --colonies
```

## Prosperity 1E & Empires

### Big Time

```
--exact --cards Capital GladiatorFortune PatricianEmporium RoyalBlacksmith Villa Bank Forge GrandMarket Loan RoyalSeal Dominate Obelisk --setup Obelisk:GladiatorFortune --colonies
```

- The recommendation doesn't say which pile Obelisk uses: Gladiator/Fortune is used here.
- Prosperity Second Edition Changes: out – Loan, Royal Seal; in – Investment, Tiara
- Second Edition Changes: out – Loan, Royal Seal; in – Investment, Tiara

### Gilded Gates

```
--exact --cards ChariotRace CityQuarter EncampmentPlunder Groundskeeper WildHunt Bishop Mint Monument Peddler Talisman Basilica Palace --colonies
```

- Prosperity Second Edition Changes: out – Bishop, Monument, Talisman; in – Anvil, Collection, War Chest
- Second Edition Changes: out – Bishop, Monument, Talisman; in – Anvil, Collection, War Chest

## Prosperity & Nocturne

### Day at the Races

```
--exact --cards BlessedVillage Cemetery Druid Tormentor TragicHero Anvil Bishop Clerk Peddler Watchtower --setup Druid:TheForestsGift,TheRiversGift,TheSwampsGift --colonies
```

### Treasures of the Night

```
--exact --cards Crypt Guardian NightWatchman Raider Vampire Charlatan CrystalBall Investment Tiara WarChest --colonies
```

## Prosperity 1E & Nocturne

### Day at the Races

```
--exact --cards BlessedVillage Cemetery Druid Tormentor TragicHero Bishop Peddler Talisman TradeRoute Watchtower --setup Druid:TheForestsGift,TheRiversGift,TheSwampsGift --colonies
```

- Prosperity Second Edition Changes: out – Talisman, Trade Route; in – Anvil, Clerk
- Second Edition Changes: out – Talisman, Trade Route; in – Anvil, Clerk

### Treasures of the Night

```
--exact --cards Crypt Guardian NightWatchman Raider Vampire Bank Contraband Loan RoyalSeal Venture --colonies
```

- Prosperity Second Edition Changes: out – Bank, Contraband, Loan, Royal Seal, Venture; in – Charlatan, Crystal Ball, Investment, Tiara, War Chest
- Second Edition Changes: out – Bank, Contraband, Loan, Royal Seal, Venture; in – Charlatan, Crystal Ball, Investment, Tiara, War Chest

## Cornucopia & Guilds alone

### Baking Contest

```
--exact --cards Baker Farrier Hamlet Herald HuntingParty Joust Menagerie Remake Shop Stonemason
```

### Misfortune

```
--exact --cards Advisor CandlestickMaker Carnival Fairgrounds Farmhands HornofPlenty Infirmary Jester MerchantGuild Soothsayer
```

## Cornucopia & Guilds 1E alone

### Baking Contest

```
--exact --cards Baker FarmingVillage Harvest Herald Journeyman Masterpiece Menagerie Remake Stonemason Tournament
```

- Second Edition Changes: out – Farming Village, Harvest, Journeyman, Masterpiece, Tournament; in – Farrier, Hamlet, Hunting Party, Joust, Shop

### Misfortune

```
--exact --cards Advisor CandlestickMaker Doctor Fairgrounds FarmingVillage FortuneTeller HorseTraders Jester Soothsayer Taxman
```

- Second Edition Changes: out – Doctor, Farming Villager, Fortune Teller, Horse Traders, Taxman; in – Carnival, Farmhands, Infirmary, Horn of Plenty, Merchant Guild

## Cornucopia & Guilds & Hinterlands

### Blue Harvest

```
--exact --cards Farrier Ferryman Hamlet HornofPlenty Joust FoolsGold Trail Tunnel Weaver WitchsHut --setup Ferryman:GuardDog
```

### Exchanges

```
--exact --cards Butcher Herald Soothsayer Stonemason YoungWitch BorderVillage Cauldron Develop Stables Trader --setup Bane:Oasis
```

## Cornucopia & Guilds 1E & Hinterlands 1E

### Blue Harvest

```
--exact --cards Hamlet HornofPlenty HorseTraders Jester Tournament FoolsGold Mandarin NobleBrigand Trader Tunnel
```

- Hinterlands Second Edition Changes: out – Mandarin, Noble Brigand, Trader; in – Trail, Weaver, Witch's Hut
- Second Edition Changes: out – Mandarin, Noble Brigand, Trader; in – Trail, Weaver, Witch's Hut

### Exchanges

```
--exact --cards Butcher Herald Masterpiece Soothsayer Stonemason BorderVillage Develop IllGottenGains Stables Trader
```

- Hinterlands Second Edition Changes: out – Ill-Gotten Gains; in – Cauldron
- Second Edition Changes: out – Ill-Gotten Gains; in – Cauldron

### Road to Riches

```
--exact --cards Advisor Baker CandlestickMaker Journeyman MerchantGuild Crossroads Farmland Highway SpiceMerchant Tunnel
```

- This kingdom was unchanged between Hinterlands 1E and 2E.

### Traveling Circus

```
--exact --cards Fairgrounds FarmingVillage HuntingParty Jester Menagerie BorderVillage Embassy FoolsGold NomadCamp Oasis
```

- This kingdom was unchanged between Hinterlands 1E and 2E.

## Cornucopia & Guilds 1E & Hinterlands 2E

### Blue Harvest

```
--exact --cards Hamlet HornofPlenty HorseTraders Jester Tournament FoolsGold Trail Tunnel Weaver WitchsHut
```

- Second Edition Changes: out – Horse Traders, Jester, Tournament; in – Farrier, Ferryman, Guard Dog, Joust
- Cornucopia & Guilds Second Edition Changes: out – Horse Traders, Jester, Tournament; in – Farrier, Ferryman, Guard Dog, Joust

### Exchanges

```
--exact --cards Butcher Herald Masterpiece Soothsayer Stonemason BorderVillage Cauldron Develop Stables Trader
```

- Second Edition Changes: out – Masterpiece; in – Oasis, Young Witch
- Cornucopia & Guilds Second Edition Changes: out – Masterpiece; in – Oasis, Young Witch

## Cornucopia & Guilds 1E & Dark Ages

### Class Struggle

```
--exact --cards Butcher Doctor Journeyman MerchantGuild Taxman Feodum Fortress Knights MarketSquare PoorHouse --shelters
```

- This kingdom was completely removed in Cornucopia & Guilds 2E.

### Dark Carnival

```
--exact --cards Fairgrounds Hamlet HornofPlenty Menagerie BandofMisfits Cultist Fortress Hermit JunkDealer Knights --shelters
```

- Second Edition Changes: out – Band of Misfits; in – Death Cart, Ferryman
- Cornucopia & Guilds Second Edition Changes: out – Band of Misfits; in – Death Cart, Ferryman

### Stoneground

```
--exact --cards Advisor Baker CandlestickMaker Plaza Stonemason HuntingGrounds Ironmonger Marauder Procession Rogue --shelters
```

- Second Edition Changes: out – Baker, Candlestick Maker; in – Farrier, Shop

### To the Victor

```
--exact --cards Harvest HuntingParty Remake Tournament BanditCamp Counterfeit DeathCart Marauder Pillage Sage --shelters
```

- This kingdom was completely removed in Cornucopia & Guilds 2E.

## Cornucopia & Guilds & Dark Ages

### Dark Carnival

```
--exact --cards Fairgrounds Ferryman Hamlet HornofPlenty Menagerie Cultist DeathCart Hermit JunkDealer Knights --setup Ferryman:Fortress --shelters
```

### Stoneground

```
--exact --cards Advisor Farrier Plaza Shop Stonemason HuntingGrounds Ironmonger Marauder Procession Rogue --shelters
```

## Cornucopia & Guilds & Adventures

### Queen of Tan

```
--exact --cards Duplicate Guide Ratcatcher RoyalCarriage Transmogrify Advisor Herald Journeyman MerchantGuild YoungWitch Pathfinding Save --setup Bane:CoinoftheRealm
```

### The Hero's Return

```
--exact --cards Artificer Miser Page Ranger Relic Carnival Farmhands Footpad Menagerie Shop TravellingFair
```

## Cornucopia & Guilds 1E & Adventures

### Queen of Tan

```
--exact --cards CoinoftheRealm Duplicate Guide Ratcatcher RoyalCarriage Advisor Butcher CandlestickMaker Herald Journeyman Pathfinding Save
```

- Cornucopia & Guilds Second Edition Changes: out – Butcher, Candlestick Maker; in – Merchant Guild, Transmogrify, Young Witch
- Second Edition Changes: out – Butcher, Candlestick Maker; in – Merchant Guild, Transmogrify, Young Witch

### Seacraft and Witchcraft

```
--exact --cards Peasant Storyteller SwampHag Transmogrify WineMerchant FortuneTeller Hamlet HornofPlenty Tournament YoungWitch Ferry Seaway --setup Bane:Guide
```

- This kingdom was completely removed in Cornucopia & Guilds 2E.

### Spendthrift

```
--exact --cards Artificer Gear Magpie Miser Storyteller Doctor Masterpiece MerchantGuild Soothsayer Stonemason LostArts
```

- This kingdom was completely removed in Cornucopia & Guilds 2E.

### The Hero's Return

```
--exact --cards Artificer Miser Page Ranger Relic Fairgrounds FarmingVillage HorseTraders Jester Menagerie TravellingFair
```

- Cornucopia & Guilds Second Edition Changes: out – Fairgrounds, Farming Village, Horse Traders, Jester; in – Carnival, Farmhands, Footpad, Shop
- Second Edition Changes: out – Fairgrounds, Farming Village, Horse Traders, Jester; in – Carnival, Farmhands, Footpad, Shop

## Cornucopia & Guilds & Empires

### Cash Flow

```
--exact --cards Baker Carnival Herald Infirmary Soothsayer Castles CityQuarter Engineer GladiatorFortune RoyalBlacksmith Baths MountainPass
```

### Zookeepers

```
--exact --cards Ferryman Jester Menagerie Remake Shop Groundskeeper Overlord Sacrifice SettlersBustlingVillage WildHunt Annex Colonnade --setup Ferryman:Villa
```

## Cornucopia & Guilds 1E & Empires

### Cash Flow

```
--exact --cards Baker Butcher Doctor Herald Soothsayer Castles CityQuarter Engineer GladiatorFortune RoyalBlacksmith Baths MountainPass
```

- Second Edition Changes: out – Butcher, Doctor; in – Carnival, Infirmary, Villa
- Cornucopia & Guilds Second Edition Changes: out – Butcher, Doctor; in – Carnival, Infirmary, Villa

### Zookeepers

```
--exact --cards Fairgrounds HorseTraders Jester Menagerie Tournament Overlord Sacrifice SettlersBustlingVillage Villa WildHunt Annex Colonnade
```

- Second Edition Changes: out – Fairgrounds, Horse Traders, Tournament; in – Groundskeeper, Ferryman, Remake, Shop
- Cornucopia & Guilds Second Edition Changes: out – Fairgrounds, Horse Traders, Tournament; in – Groundskeeper, Ferryman, Remake, Shop

## Cornucopia & Guilds & Nocturne

### Happy Chaos

```
--exact --cards Carnival Infirmary Jester Shop YoungWitch BlessedVillage Changeling FaithfulHound SacredGrove SecretCave --setup Bane:Leprechaun
```

### The Endless Fair

```
--exact --cards Baker Carnival Fairgrounds Farmhands MerchantGuild DevilsWorkshop Exorcist Monastery Pixie Shepherd
```

## Cornucopia & Guilds 1E & Nocturne

### Happy Chaos

```
--exact --cards Doctor Harvest Herald Jester Masterpiece BlessedVillage Changeling FaithfulHound Fool SacredGrove
```

- Second Edition Changes: out – Doctor, Fool, Harvest, Herald, Masterpiece; in – Carnival, Infirmary, Leprechaun, Secret Cave, Shop, Young Witch
- Cornucopia & Guilds Second Edition Changes: out – Doctor, Fool, Harvest, Herald, Masterpiece; in – Carnival, Infirmary, Leprechaun, Secret Cave, Shop, Young Witch

### The Endless Fair

```
--exact --cards Baker Fairgrounds FarmingVillage FortuneTeller MerchantGuild DevilsWorkshop Exorcist Monastery Pixie Shepherd
```

- Second Edition Changes: out – Farming Village, Fortune Teller; in – Carnival, Farmhands
- Cornucopia & Guilds Second Edition Changes: out – Farming Village, Fortune Teller; in – Carnival, Farmhands

## Hinterlands alone

### Bargains

```
--exact --cards BorderVillage Cauldron FoolsGold Haggler Highway Scheme Souk Trader Trail Wheelwright
```

### Introduction

```
--exact --cards Cartographer Crossroads Develop JackofAllTrades Margrave Nomads Oasis SpiceMerchant Stables Weaver
```

## Hinterlands 1E alone

### Bargains

```
--exact --cards BorderVillage Cache Duchess FoolsGold Haggler Highway NomadCamp Scheme SpiceMerchant Trader
```

- Second Edition Changes: out – Cache, Duchess, Nomad Camp, Spice Merchant; in – Cauldron, Souk, Trail, Wheelwright

### Fair Trades

```
--exact --cards BorderVillage Cartographer Develop Duchess Farmland IllGottenGains NobleBrigand SilkRoad Stables Trader
```

- This kingdom was completely removed in Hinterlands 1E.

### Gambits

```
--exact --cards Cartographer Crossroads Embassy Inn JackofAllTrades Mandarin NomadCamp Oasis Oracle Tunnel
```

- This kingdom was completely removed.

### Introduction

```
--exact --cards Cache Crossroads Develop Haggler JackofAllTrades Margrave NomadCamp Oasis SpiceMerchant Stables
```

- Second Edition Changes: out – Cache, Haggler, Nomad Camp; in – Cartographer, Nomads, Weaver

## Hinterlands & Dark Ages

### Expeditions

```
--exact --cards Altar Catacombs Ironmonger PoorHouse Storeroom Highway Nomads Oasis Scheme SpiceMerchant --shelters
```

### Far From Home

```
--exact --cards Catacombs Count Feodum Fortress WanderingMinstrel Cartographer Develop FoolsGold Weaver WitchsHut --shelters
```

## Hinterlands 1E & Dark Ages

### Expeditions

```
--exact --cards Altar Catacombs Ironmonger PoorHouse Storeroom Crossroads Farmland Highway SpiceMerchant Tunnel --shelters
```

- Hinterlands Second Edition Changes: out – Crossroads, Farmland, Tunnel; in – Nomads, Oasis, Scheme
- Second Edition Changes: out – Crossroads, Farmland, Tunnel; in – Nomads, Oasis, Scheme

### Far From Home

```
--exact --cards Beggar Count Feodum Marauder WanderingMinstrel Cartographer Develop Embassy FoolsGold Haggler --shelters
```

- Hinterlands Second Edition Changes: out – Beggar, Embassy, Haggler, Marauder; in – Catacombs, Fortress, Weaver, Witch's Hut
- Second Edition Changes: out – Beggar, Embassy, Haggler, Marauder; in – Catacombs, Fortress, Weaver, Witch's Hut

## Hinterlands & Adventures

### Journeys

```
--exact --cards BridgeTroll DistantLands Giant Guide Ranger Cartographer Crossroads Highway Inn Trail Expedition Inheritance
```

### Traders and Raiders

```
--exact --cards HauntedWoods LostCity Page Port WineMerchant Berserker GuardDog Haggler SpiceMerchant Trader Raid
```

## Hinterlands 1E & Adventures

### Journeys

```
--exact --cards BridgeTroll DistantLands Giant Guide Ranger Cartographer Crossroads Highway Inn SilkRoad Expedition Inheritance
```

- Hinterlands Second Edition Changes: out – Silk Road; in – Trail
- Second Edition Changes: out – Silk Road; in – Trail

### Traders and Raiders

```
--exact --cards HauntedWoods LostCity Page Port WineMerchant Develop Farmland Haggler SpiceMerchant Trader Raid
```

- Hinterlands Second Edition Changes: out – Develop, Farmland; in – Berserker, Guard Dog
- Second Edition Changes: out – Develop, Farmland; in – Berserker, Guard Dog

## Hinterlands & Empires

### Expansion

```
--exact --cards Castles Charm EncampmentPlunder Engineer Legionary Farmland Oasis SpiceMerchant Stables Tunnel Battlefield Fountain
```

### Simple Plans

```
--exact --cards CatapultRocks Enchantress Forum PatricianEmporium Villa BorderVillage Cauldron Haggler Stables Wheelwright Donate Labyrinth
```

## Hinterlands 1E & Empires

### Expansion

```
--exact --cards Castles Charm EncampmentPlunder Engineer Legionary Cache Farmland Highway SpiceMerchant Tunnel Battlefield Fountain
```

- Hinterlands Second Edition Changes: out – Cache, Highway; in – Oasis, Stables
- Second Edition Changes: out – Cache, Highway; in – Oasis, Stables

### Simple Plans

```
--exact --cards CatapultRocks Forum PatricianEmporium Temple Villa BorderVillage Develop Haggler IllGottenGains Stables Donate Labyrinth
```

- Hinterlands Second Edition Changes: out – Develop, Ill-Gotten Gains, Temple; in – Cauldron, Enchantress, Wheelwright
- Second Edition Changes: out – Develop, Ill-Gotten Gains, Temple; in – Cauldron, Enchantress, Wheelwright

## Hinterlands & Nocturne

### Counting Sheep

```
--exact --cards Crossroads Farmland Oasis Tunnel Weaver Crypt Leprechaun Pooka SecretCave Shepherd
```

### Search Party

```
--exact --cards Cartographer Inn Oasis Scheme Souk Cobbler Conclave Druid FaithfulHound Werewolf --setup Druid:TheMountainsGift,TheSkysGift,TheSunsGift
```

## Hinterlands 1E & Nocturne

### Counting Sheep

```
--exact --cards Crossroads Farmland Haggler NobleBrigand Tunnel Bard Crypt Leprechaun Pooka Shepherd
```

- Second Edition Changes: out – Bard, Haggler, Noble Brigand; in – Oasis, Secret Cave, Weaver
- Hinterlands Second Edition Changes: out – Bard, Haggler, Noble Brigand; in – Oasis, Secret Cave, Weaver

### Search Party

```
--exact --cards Cartographer Highway Inn Oasis Scheme Cobbler Conclave Druid FaithfulHound Werewolf --setup Druid:TheMountainsGift,TheSkysGift,TheSunsGift
```

- Second Edition Changes: out – Highway; in – Souk
- Hinterlands Second Edition Changes: out – Highway; in – Souk

## Dark Ages alone

### Grim Parade

```
--exact --cards Armory BandofMisfits Catacombs Cultist Forager Fortress HuntingGrounds Knights MarketSquare Procession --shelters
```

### Playing Chess With Death

```
--exact --cards BanditCamp Graverobber JunkDealer Mystic Pillage Rats Sage Scavenger Storeroom Vagrant --shelters
```

## Dark Ages & Adventures

### Cemetery Polka

```
--exact --cards Amulet CaravanGuard Hireling Peasant Relic Graverobber Marauder Procession Rogue WanderingMinstrel Alms --shelters
```

### Groovy Decay

```
--exact --cards Dungeon HauntedWoods Ratcatcher Raze Transmogrify Cultist DeathCart Fortress Knights Rats LostArts Pathfinding --shelters
```

## Dark Ages & Empires

### The Squire's Ritual

```
--exact --cards Feodum Hermit Ironmonger Rogue Squire Archive CatapultRocks Crown PatricianEmporium SettlersBustlingVillage Ritual Museum --shelters
```

### Tomb of the Rat King

```
--exact --cards DeathCart Fortress Pillage Rats Storeroom Castles ChariotRace CityQuarter Legionary Sacrifice Advance Tomb --shelters
```

### Triumph of the Bandit King

```
--exact --cards BanditCamp Catacombs HuntingGrounds MarketSquare Procession Capital Charm Engineer Groundskeeper Legionary Triumph DefiledShrine --shelters
```

## Dark Ages & Nocturne

### Grave Matters

```
--exact --cards Armory Forager Graverobber MarketSquare Squire Cemetery CursedVillage Necromancer Skulk Tormentor --shelters
```

### Rats and Bats

```
--exact --cards Catacombs Count Fortress Hermit Rats Changeling DevilsWorkshop SacredGrove Tracker Vampire --shelters
```

## Adventures alone

### Expert Intro

```
--exact --cards CaravanGuard CoinoftheRealm HauntedWoods LostCity Magpie Peasant Raze SwampHag Transmogrify WineMerchant Mission Plan
```

### Gentle Intro

```
--exact --cards Amulet DistantLands Dungeon Duplicate Giant Hireling Port Ranger Ratcatcher TreasureTrove ScoutingParty
```

## Adventures & Empires

### Area Control

```
--exact --cards CoinoftheRealm Page Relic TreasureTrove WineMerchant Capital CatapultRocks Charm Crown FarmersMarket Banquet Keep
```

### No Money No Problems

```
--exact --cards Dungeon Duplicate Hireling Peasant Transmogrify Archive EncampmentPlunder RoyalBlacksmith Temple Villa Mission BanditFort
```

## Adventures & Nocturne

### Lost in the Woods

```
--exact --cards CaravanGuard Guide HauntedWoods Hireling Ranger BlessedVillage Druid Fool SacredGrove Tracker Pilgrimage --setup Druid:TheSkysGift,TheFieldsGift,TheSeasGift
```

### Monster Mash

```
--exact --cards BridgeTroll Giant Messenger Ratcatcher Storyteller Conclave Guardian Pixie Vampire Werewolf Quest
```

## Empires alone

### Advanced Intro

```
--exact --cards Archive Capital CatapultRocks Crown Enchantress GladiatorFortune Groundskeeper RoyalBlacksmith SettlersBustlingVillage Temple Arena TriumphalArch
```

### Basic Intro

```
--exact --cards Castles ChariotRace CityQuarter Engineer FarmersMarket Forum Legionary PatricianEmporium Sacrifice Villa Wedding Tower
```

## Empires & Nocturne

### Luftschloss

```
--exact --cards Archive Castles CatapultRocks Engineer Temple Cemetery Changeling Exorcist Fool Shepherd Tomb
```

### Pooka Pranks

```
--exact --cards ChariotRace Forum Groundskeeper Sacrifice SettlersBustlingVillage FaithfulHound GhostTown Pixie Pooka Skulk Banquet
```

## Nocturne alone

### Dusk

```
--exact --cards BlessedVillage Cobbler DenofSin FaithfulHound Fool Monastery NightWatchman Shepherd Tormentor TragicHero
```

### Midnight

```
--exact --cards Conclave Crypt CursedVillage DevilsWorkshop Druid Exorcist Leprechaun Pooka Raider SecretCave --setup Druid:TheFlamesGift,TheSwampsGift,TheWindsGift
```

## Kingdoms that can't be set up

Recommended, but against the rules, so the server refuses them: a test checks that it does.

### Bounty of the Hunt

```
--exact --cards Ferryman HornofPlenty HuntingParty Joust Menagerie Cellar Festival Militia Moneylender Smithy --setup Ferryman:Farrier
```

- Note that Farrier is chosen as the pile for Ferryman even though it doesn't cost $3 or $4. This is a mistake but the recommendation is to use Farrier anyway.

## Not playable yet

Kingdoms with cards of sets that aren't in the game: what each is missing.

- **Capture the Flag** (Dominion & Renaissance): Flag Bearer, Lackeys, Scholar, Swashbuckler, Villain, Barracks, Pageant
- **It Takes a Villager** (Dominion & Renaissance): Acting Troupe, Cargo Ship, Recruiter, Seer, Treasurer, Road Network
- **Garden of Cats** (Dominion & Menagerie): Black Cat, Displace, Sanctuary, Scrap, Toil, Way of the Mole
- **Pony Express** (Dominion & Menagerie): Barge, Destrier, Paddock, Stockpile, Supplies, Stampede, Way of the Seal
- **Allies for Beginners** (Dominion & Allies): Broker, Capital City, Galleria, Odysseys, Sycophant, Crafters' Guild
- **Warring Shopkeepers** (Dominion & Allies): Clashes, Emissary, Guildmaster, Royal Galley, Town, League of Shopkeepers
- **Basic Looting** (Dominion & Plunder): Frigate, Harbor Village, Maroon, Pilgrim, Sack of Loot, Trait for Harbor Village: Tireless
- **Voodoo** (Dominion & Plunder): Buried Treasure, First Mate, Flagship, Gondola, Shaman, Maelstrom, Trait for Festival: Cursed
- **Money to Burn** (Dominion & Rising Sun): Change, Craftsman, Poet, Ronin, Snake Witch, Gather, Panic
- **Spring Forward** (Dominion & Rising Sun): Gold Mine, Mountain Shrine, Riverboat, Root Cellar, Tanuki, Card for Riverboat: Market, Rapid Expansion
- **Clockwork Court** (Intrigue & Renaissance): Acting Troupe, Inventor, Research, Scepter, Scholar, Fleet, Sinister Plot
- **Memento Mori** (Intrigue & Renaissance): Experiment, Flag Bearer, Patron, Recruiter, Silk Merchant, Citadel
- **Dog & Pony Show** (Intrigue & Menagerie): Camel Train, Cavalry, Goatherd, Paddock, Sheepdog, Commerce, Way of the Horse
- **Explosions** (Intrigue & Menagerie): Animal Fair, Bounty Hunter, Coven, Hunting Lodge, Scrap, Populate, Way of the Squirrel
- **Dark Dealings** (Intrigue & Allies): Broker, Contract, Courier, Hunter, Townsfolk, Circle of Witches
- **Pawns and Underlings** (Intrigue & Allies): Innkeeper, Merchant Camp, Swap, Underling, Wizards, Plateau Shepherds
- **Breaking Eggs** (Intrigue & Plunder): Buried Treasure, Jewelled Egg, Mapmaker, Maroon, Quartermaster, Trait for Maroon: Reckless
- **Landlubbers** (Intrigue & Plunder): Cutthroat, Fortune Hunter, Pendant, Pilgrim, Wealthy Village, Avoid, Trait for Conspirator: Friendly
- **Cold Calculation** (Intrigue & Rising Sun): Craftsman, Ninja, Snake Witch, Tanuki, Tea House, Amass, Harsh Winter
- **Solving the Puzzle** (Intrigue & Rising Sun): Artist, Gold Mine, Mountain Shrine, Riverboat, Ronin, Card for Riverboat: Upgrade, Enlightenment
- **Digging for Treasure** (Seaside & Renaissance): Border Guard, Flag Bearer, Inventor, Sculptor, Swashbuckler, Crop Rotation, Silos
- **Digging for Treasure** (Seaside 1E & Renaissance): Border Guard, Flag Bearer, Inventor, Sculptor, Swashbuckler, Crop Rotation, Silos
- **Free Shipping** (Seaside & Renaissance): Acting Troupe, Cargo Ship, Lackeys, Research, Spices, Innovation
- **Free Shipping** (Seaside 1E & Renaissance): Acting Troupe, Cargo Ship, Lackeys, Research, Spices, Innovation
- **Innsmouth** (Seaside & Menagerie): Animal Fair, Barge, Coven, Groom, Sheepdog, Invest, Way of the Goat
- **Innsmouth** (Seaside 1E & Menagerie): Animal Fair, Barge, Coven, Fisherman, Sheepdog, Invest, Way of the Goat
- **Ruritania** (Seaside & Menagerie): Bounty Hunter, Cavalry, Falconer, Sleigh, Village Green, Alliance, Way of the Monkey
- **Ruritania** (Seaside 1E & Menagerie): Bounty Hunter, Cavalry, Falconer, Sleigh, Village Green, Alliance, Way of the Monkey
- **Forward Thinking** (Seaside & Allies): Guildmaster, Highwayman, Odysseys, Royal Galley, Sentinel, Cave Dwellers
- **Forward Thinking** (Seaside 1E & Allies): Guildmaster, Highwayman, Odysseys, Royal Galley, Sentinel, Cave Dwellers
- **Treasure Hunt** (Seaside 1E & Allies): Emissary, Forts, Marquis, Swap, Town, Market Towns
- **Treasure Island** (Seaside & Plunder): Abundance, Buried Treasure, Crew, Longship, Stowaway, Launch, Trait for Treasure Map: Inherited
- **Wine-dark Seas** (Seaside & Plunder): Cabin Boy, Cage, Enlarge, Frigate, Rope, Trait for Frigate: Cheap
- **Invasion Fleet** (Seaside & Rising Sun): Alley, Kitsune, Ninja, Rice Broker, Riverboat, Card for Riverboat: Bazaar, Pile for Approaching Army: Blockade, Approaching Army
- **Island People** (Seaside & Rising Sun): Craftsman, Imperial Envoy, Rice, River Shrine, Snake Witch, Kintsugi, Great Leader
- **Peek-a-boo** (Alchemy & Renaissance): Cargo Ship, Improve, Lackeys, Patron, Sculptor, Silk Merchant, Cathedral
- **Class of '20** (Alchemy & Menagerie): Cavalry, Coven, Hunting Lodge, Kiln, Livery, Wayfarer, Delay, Way of the Owl
- **Recursion** (Alchemy & Allies): Barbarian, Galleria, Importer, Merchant Camp, Modify, Wizards, Coastal Haven
- **Special Delivery** (Alchemy & Plunder): Flagship, Jewelled Egg, Mining Road, Swamp Shacks, Tools, Trickster, Deliver, Trait for Golem: Cursed
- **Fast Track** (Alchemy & Rising Sun): Fishmonger, Imperial Envoy, Riverboat, Root Cellar, Rustic Village, Samurai, Card for Riverboat: Apprentice, Progress
- **Lazy Mischief** (Alchemy & Rising Sun): Alley, Aristocrat, Change, Kitsune, Litter, Ninja, Receive Tribute, Biding Time
- **Dreamers of Dreams** (Prosperity & Renaissance): Cargo Ship, Old Witch, Priest, Scepter, Scholar, Academy
- **Dreamers of Dreams** (Prosperity 1E & Renaissance): Cargo Ship, Old Witch, Priest, Scepter, Scholar, Academy
- **Movers and Shakers** (Prosperity & Renaissance): Hideout, Patron, Research, Treasurer, Villain, Capitalism, Citadel
- **Birth of a Nation** (Prosperity 1E & Menagerie): Animal Fair, Camel Train, Mastermind, Paddock, Stockpile, Reap, Way of the Otter
- **Limited Time Offer** (Prosperity & Menagerie): Destrier, Displace, Fisherman, Supplies, Wayfarer, Desperation, Way of the Frog
- **Limited Time Offer** (Prosperity 1E & Menagerie): Destrier, Displace, Fisherman, Supplies, Wayfarer, Desperation, Way of the Frog
- **Otter Chaos** (Prosperity & Menagerie): Animal Fair, Camel Train, Hunting Lodge, Mastermind, Paddock, Reap, Way of the Otter
- **Bank of Toadies** (Prosperity & Allies): Broker, Marquis, Odysseys, Sycophant, Town, League of Bankers
- **Bank of Toadies** (Prosperity 1E & Allies): Broker, Marquis, Odysseys, Sycophant, Town, League of Bankers
- **Inventing Mania** (Prosperity & Allies): Augurs, Bauble, Capital City, Carpenter, Importer, Family of Inventors
- **Inventing Mania** (Prosperity 1E & Allies): Augurs, Bauble, Capital City, Carpenter, Importer, Family of Inventors
- **Buying Happiness** (Prosperity & Plunder): Cage, Mining Road, Pendant, Stowaway, Swamp Shacks, Looting, Trait for Magnate: Fawning
- **Pretty Trinkets** (Prosperity & Plunder): Figurine, Jewelled Egg, King's Cache, Rope, Silver Mine, Trait for Rope: Fated
- **Autumn Harvest** (Prosperity & Rising Sun): Aristocrat, Change, Imperial Envoy, Ninja, Rustic Village, Continue, Good Harvest
- **River Trade** (Prosperity & Rising Sun): Craftsman, Litter, River Shrine, Riverboat, Root Cellar, Card for Riverboat: City, Flourishing Trade
- **Combo Corner** (Cornucopia & Guilds & Renaissance): Ducat, Experiment, Hideout, Sculptor, Seer, Mountain Village, Canal
- **Combo Corner** (Cornucopia & Guilds 1E & Renaissance): Ducat, Experiment, Hideout, Sculptor, Seer, Canal
- **Filling the Coffers** (Cornucopia & Guilds & Renaissance): Priest, Recruiter, Spices, Swashbuckler, Treasurer, City Gate, Star Chart
- **Filling the Coffers** (Cornucopia & Guilds 1E & Renaissance): Priest, Recruiter, Spices, Swashbuckler, Treasurer, City Gate, Star Chart
- **Living in Exile** (Cornucopia & Guilds & Menagerie): Gatekeeper, Hostelry, Livery, Scrap, Stockpile, Enclave, Way of the Mule
- **Living in Exile** (Cornucopia & Guilds 1E & Menagerie): Gatekeeper, Hostelry, Livery, Scrap, Stockpile, Enclave, Way of the Mule
- **Thrill of the Hunt** (Cornucopia & Guilds & Menagerie): Black Cat, Bounty Hunter, Camel Train, Mastermind, Village Green, Pursue, Way of the Rat
- **Thrill of the Hunt** (Cornucopia & Guilds 1E & Menagerie): Black Cat, Bounty Hunter, Camel Train, Mastermind, Village Green, Pursue, Way of the Rat
- **Forest Scouts** (Cornucopia & Guilds & Allies): Augurs, Emissary, Innkeeper, Royal Galley, Sentinel, Forest Dwellers
- **Forest Scouts** (Cornucopia & Guilds 1E & Allies): Augurs, Emissary, Innkeeper, Royal Galley, Sentinel, Forest Dwellers
- **Huge Collections** (Cornucopia & Guilds & Allies): Clashes, Contract, Forts, Galleria, Sentinel, Woodworkers' Guild
- **Huge Collections** (Cornucopia & Guilds 1E & Allies): Clashes, Contract, Forts, Galleria, Sentinel, Woodworkers' Guild
- **Of Heralds and Hunters** (Cornucopia & Guilds & Plunder): Cabin Boy, Flagship, Fortune Hunter, Pendant, Pickaxe, Trait for Fortune Hunter: Inspiring
- **Of Heralds and Hunters** (Cornucopia & Guilds 1E & Plunder): Cabin Boy, Flagship, Fortune Hunter, Pendant, Pickaxe, Trait for Fortune Hunter: Inspiring
- **Through the Swamp** (Cornucopia & Guilds 1E & Plunder): Cage, Pilgrim, Swamp Shacks, Taskmaster, Tools, Journey, Trait for Pilgrim: Patient
- **From the Shadows** (Cornucopia & Guilds & Rising Sun): Alley, Artist, Fishmonger, Poet, Tanuki, Gather, Rapid Expansion
- **Winter Solstice** (Cornucopia & Guilds & Rising Sun): Change, Daimyo, Gold Mine, Snake Witch, Tea House, Harsh Winter
- **A Penny Saved** (Hinterlands & Renaissance): Ducat, Patron, Scepter, Seer, Swashbuckler, Barracks, Guildhall
- **A Penny Saved** (Hinterlands 1E & Renaissance): Ducat, Patron, Scepter, Seer, Swashbuckler, Barracks, Guildhall
- **Sweetened Deals** (Hinterlands & Renaissance): Flag Bearer, Lackeys, Mountain Village, Silk Merchant, Spices, Silos
- **Sweetened Deals** (Hinterlands 1E & Renaissance): Flag Bearer, Lackeys, Mountain Village, Silk Merchant, Spices, Silos
- **Big Blue** (Hinterlands & Menagerie): Black Cat, Falconer, Sheepdog, Sleigh, Village Green, Banish, Way of the Turtle
- **Big Blue** (Hinterlands 1E & Menagerie): Black Cat, Falconer, Sheepdog, Sleigh, Village Green, Banish, Way of the Turtle
- **Intersection** (Hinterlands & Menagerie): Cardinal, Hostelry, Livery, Mastermind, Supplies, Card for Mouse: Crossroads, Gamble, Way of the Mouse
- **Intersection** (Hinterlands 1E & Menagerie): Cardinal, Hostelry, Livery, Mastermind, Supplies, Card for Mouse: Crossroads, Gamble, Way of the Mouse
- **Expertise** (Hinterlands 1E & Allies): Barbarian, Highwayman, Specialist, Townsfolk, Underling, Order of Masons
- **Longest Tunnel** (Hinterlands & Allies): Bauble, Capital City, Carpenter, Contract, Innkeeper, Fellowship of Scribes
- **Longest Tunnel** (Hinterlands 1E & Allies): Bauble, Capital City, Carpenter, Contract, Innkeeper, Fellowship of Scribes
- **Desert Dreams** (Hinterlands & Plunder): Enlarge, Grotto, Harbor Village, Mapmaker, Pendant, Trait for Nomads: Reckless
- **Viking Schemes** (Hinterlands & Plunder): Cabin Boy, Crew, Crucible, Frigate, Wealthy Village, Scrounge, Trait for Berserker: Rich
- **Paperwork** (Hinterlands & Rising Sun): Craftsman, Imperial Envoy, River Shrine, Riverboat, Tanuki, Card for Riverboat: Witch's Hut, Foresight, Bureaucracy
- **Swift Hands** (Hinterlands & Rising Sun): Alley, Ronin, Rustic Village, Samurai, Snake Witch, Progress
- **Sewer Rats** (Dark Ages & Renaissance): Flag Bearer, Improve, Lackeys, Mountain Village, Research, Crop Rotation, Sewers
- **Stargazing** (Dark Ages & Renaissance): Border Guard, Patron, Seer, Silk Merchant, Swashbuckler, Star Chart
- **Friendly Carnage** (Dark Ages & Menagerie): Animal Fair, Cardinal, Falconer, Goatherd, Hunting Lodge, Ride, Way of the Camel
- **Gift Horses** (Dark Ages & Menagerie): Camel Train, Destrier, Displace, Paddock, Scrap, Bargain, Way of the Butterfly
- **Grave Business** (Dark Ages & Allies): Barbarian, Broker, Contract, Highwayman, Wizards, Cave Dwellers
- **Rat Traders** (Dark Ages & Allies): Emissary, Importer, Skirmisher, Swap, Townsfolk, Desert Guides
- **Dad's Rats** (Dark Ages & Plunder): First Mate, Maroon, Rope, Search, Shaman, Trait for Rats: Inherited
- **Ravagers** (Dark Ages & Plunder): Cutthroat, Enlarge, Grotto, King's Cache, Trickster, Invasion, Trait for Forager: Tireless
- **Distant Hordes** (Dark Ages & Rising Sun): Poet, Rice, Ronin, Samurai, Snake Witch, Pile for Approaching Army: Knights, Asceticism, Approaching Army
- **Pandemic** (Dark Ages & Rising Sun): Aristocrat, Fishmonger, Litter, Mountain Shrine, Rice Broker, Sickness
- **Once Upon a Time** (Adventures & Renaissance): Acting Troupe, Lackeys, Priest, Sculptor, Spices, Innovation
- **Progress** (Adventures & Renaissance): Experiment, Improve, Recruiter, Seer, Silk Merchant, Piazza
- **Horse Feathers** (Adventures & Menagerie): Destrier, Displace, Falconer, Sleigh, Stockpile, Way of the Ox
- **Sooner or Later** (Adventures & Menagerie): Barge, Gatekeeper, Groom, Mastermind, Village Green, Toil
- **Adventures in Pickpocketing** (Adventures & Allies): Augurs, Bauble, Innkeeper, Modify, Specialist, Gang of Pickpockets
- **Future Perfect** (Adventures & Allies): Forts, Marquis, Sentinel, Skirmisher, Sycophant, Market Towns
- **Rush Job** (Adventures & Plunder): Quartermaster, Secluded Shrine, Stowaway, Swamp Shacks, Tools, Rush, Trait for Wine Merchant: Shy
- **Set Sail** (Adventures & Plunder): Figurine, First Mate, Fortune Hunter, Mapmaker, Search, Trait for Artificer: Patient
- **Hero's Journey** (Adventures & Rising Sun): Aristocrat, Artist, Kitsune, Root Cellar, Samurai, Kintsugi, Biding Time
- **Wanderers** (Adventures & Rising Sun): Imperial Envoy, Litter, Poet, Ronin, Tanuki, Flourishing Trade
- **Exploring the City** (Empires & Renaissance): Cargo Ship, Experiment, Mountain Village, Priest, Sculptor, Exploration
- **Navigating the Sewers** (Empires & Renaissance): Acting Troupe, Flag Bearer, Improve, Old Witch, Scepter, Sewers
- **Detours and Shortcuts** (Empires & Menagerie): Camel Train, Fisherman, Gatekeeper, Sanctuary, transport
- **No Money Down** (Empires & Menagerie): Animal Fair, Cavalry, Sleigh, Stockpile, Wayfarer, Way of the Pig
- **Castle Wars** (Empires & Allies): Capital City, Carpenter, Clashes, Hunter, Importer, Trappers' Lodge
- **Island Empire** (Empires & Allies): Contract, Forts, Specialist, Swap, Sycophant, Island Folk
- **City Builders** (Empires & Plunder): Abundance, Crucible, Frigate, Taskmaster, Tools, Trait for Patrician/Emporium: Nearby
- **Plenty** (Empires & Plunder): Figurine, Landing Party, Mining Road, Rope, Wealthy Village, Prosper, Trait for Figurine: Friendly
- **Summer Castles** (Empires & Rising Sun): Aristocrat, Change, Rice, River Shrine, Snake Witch, Kind Emperor
- **Swept Clean** (Empires & Rising Sun): Artist, Kitsune, Mountain Shrine, Rice Broker, Root Cellar, Sea Trade, Divine Wind
- **Becoming a Monster** (Nocturne & Renaissance): Experiment, Mountain Village, Old Witch, Research, Spices, Exploration
- **True Believers** (Nocturne & Renaissance): Border Guard, Cargo Ship, Scholar, Sculptor, Villain, Cathedral, Piazza
- **Animal Crackers** (Nocturne & Menagerie): Black Cat, Goatherd, Groom, Hunting Lodge, Kiln, Enhance, Way of the Chameleon
- **Seize the Night** (Nocturne & Menagerie): Barge, Falconer, Hostelry, Sheepdog, Supplies, Seize the Day, Way of the Sheep
- **Love and Death** (Nocturne & Allies): Augurs, Bauble, Carpenter, Hunter, Sycophant, Peaceful Cult
- **Play it Again Sam** (Nocturne & Allies): Courier, Hunter, Royal Galley, Swap, Wizards, Woodworkers' Guild
- **Night of the Loot** (Nocturne & Plunder): Cabin Boy, Figurine, Pendant, Sack of Loot, Taskmaster, Trait for Taskmaster: Pious
- **Skeleton Isle** (Nocturne & Plunder): Cutthroat, King's Cache, Longship, Pilgrim, Secluded Shrine, Foray, Trait for Idol: Hasty
- **Dark Corners** (Nocturne & Rising Sun): Artist, Gold Mine, Litter, River Shrine, Tanuki, Amass, Sickness
- **Priceless Rice** (Nocturne & Rising Sun): Alley, Daimyo, Rice, Samurai, Tea House, Growth
- **Overture** (Renaissance): Acting Troupe, Experiment, Flag Bearer, Hideout, Improve, Inventor, Lackeys, Old Witch, Seer, Treasurer, Fair
- **Prelude** (Renaissance): Border Guard, Cargo Ship, Ducat, Mountain Village, Priest, Recruiter, Sculptor, Silk Merchant, Swashbuckler, Villain, Citadel, Star Chart
- **Biding Time** (Renaissance & Menagerie): Cavalry, Coven, Displace, Fisherman, Goatherd, Ducat, Priest, Recruiter, Scepter, Swashbuckler, Sinister Plot, Way of the Turtle
- **Villager Madness** (Renaissance & Menagerie): Cardinal, Groom, Kiln, Livery, Wayfarer, Border Guard, Flag Bearer, Patron, Silk Merchant, Spices, Demand, Academy
- **Age of Scribes** (Renaissance & Allies): Capital City, Galleria, Odysseys, Specialist, Underling, Acting Troupe, Inventor, Old Witch, Research, Villain, Sinister Plot, Fellowship of Scribes
- **Production Line** (Renaissance & Allies): Courier, Importer, Modify, Townsfolk, Wizards, Experiment, Mountain Village, Patron, Spices, Treasurer, Exploration, Band of Nomads
- **Circle of Life** (Renaissance & Plunder): Frigate, Jewelled Egg, Pickaxe, Search, Shaman, Acting Troupe, Experiment, Patron, Scholar, Swashbuckler, Cathedral, Trait for Scholar: Inspiring
- **Mirror Masters** (Renaissance & Plunder): Crucible, Gondola, Quartermaster, Taskmaster, Trickster, Border Guard, Cargo Ship, Flag Bearer, Seer, Spices, Mirror, Trait for Spices: Fated
- **Fresh Start** (Renaissance & Rising Sun): Border Guard, Cargo Ship, Inventor, Patron, Sculptor, Change, Daimyo, Ninja, Poet, Tea House, Receive Tribute, Divine Wind
- **Mountain of Money** (Renaissance & Rising Sun): Ducat, Experiment, Hideout, Scholar, Treasurer, Alley, Gold Mine, Kitsune, Rice Broker, Riverboat, Card for Riverboat: Seer, Guildhall, Bureaucracy
- **Intro to Exile** (Menagerie): Black Cat, Bounty Hunter, Camel Train, Cardinal, Falconer, Mastermind, Sanctuary, Stockpile, Wayfarer, March, Way of the Worm
- **Intro to Horses** (Menagerie): Animal Fair, Barge, Destrier, Goatherd, Hostelry, Livery, Paddock, Scrap, Sheepdog, Supplies, Enhance, Way of the Sheep
- **Mountain Kings** (Menagerie & Allies): Broker, Courier, Forts, Guildmaster, Skirmisher, Barge, Coven, Scrap, Supplies, Toil, Mountain Folk
- **Wise Owls** (Menagerie & Allies): Barbarian, Marquis, Merchant Camp, Town, Wizards, Animal Fair, Black Cat, Bounty Hunter, Hostelry, Hunting Lodge, Way of the Owl, Architects' Guild
- **Going Big** (Menagerie & Plunder): Animal Fair, Camel Train, Mastermind, Sanctuary, Sheepdog, Enlarge, Grotto, Harbor Village, Sack of Loot, Siren, Peril, Trait for Animal Fair: Nearby
- **Going Home** (Menagerie & Plunder): Barge, Gatekeeper, Kiln, Supplies, Gondola, Landing Party, Mapmaker, Secluded Shrine, Silver Mine, Way of the Squirrel, Trait for Gatekeeper: Cheap
- **Alternatives** (Menagerie & Rising Sun): Bounty Hunter, Coven, Paddock, Sleigh, Supplies, Alley, Craftsman, Daimyo, Ronin, Rustic Village, Sea Trade, Panic
- **Become the Ox** (Menagerie & Rising Sun): Animal Fair, Camel Train, Destrier, Livery, Wayfarer, Aristocrat, Artist, Fishmonger, Poet, Samurai, Way of the Ox, Enlightenment
- **Decisions, Decisions** (Allies): Bauble, Courier, Highwayman, Hunter, Innkeeper, Marquis, Merchant Camp, Modify, Royal Galley, Townsfolk, City-state
- **Foresight** (Allies): Augurs, Barbarian, Carpenter, Emissary, Galleria, Sentinel, Skirmisher, Specialist, Town, Underling, Order of Astrologers
- **Buried and Sunk** (Allies & Plunder): Courier, Highwayman, Merchant Camp, Odysseys, Skirmisher, Abundance, Buried Treasure, King's Cache, Landing Party, Maroon, Bury, Trait for Merchant Camp: Shy
- **Shipmates** (Allies & Plunder): Broker, Forts, Innkeeper, Modify, Sycophant, Crew, Flagship, Harbor Village, Sack of Loot, Shaman, Trait for Sycophant: Fawning, Cave Dwellers
- **Expert Traders** (Allies & Rising Sun): Augurs, Contract, Courier, Hunter, Swap, Daimyo, Fishmonger, Rice Broker, Riverboat, Rustic Village, Card for Riverboat: Barbarian, Enlightenment, Crafters' Guild
- **Feverish Crafting** (Allies & Rising Sun): Capital City, Clashes, Innkeeper, Marquis, Skirmisher, Aristocrat, Craftsman, Fishmonger, Snake Witch, Tea House, Credit, Rapid Expansion
- **Flotsam** (Plunder): Abundance, Crucible, First Mate, Fortune Hunter, Jewelled Egg, Landing Party, Mining Road, Secluded Shrine, Silver Mine, Wealthy Village, Trait for First Mate: Hasty
- **Jetsam** (Plunder): Crew, Cutthroat, Gondola, Grotto, Longship, Pickaxe, Quartermaster, Search, Siren, Stowaway, Prepare, Trait for Grotto: Pious
- **Buried in Booty** (Plunder & Rising Sun): First Mate, Flagship, King's Cache, Pendant, Taskmaster, Gold Mine, Ninja, Poet, Rice Broker, Tanuki, Prosper, Growth
- **Shiny Things** (Plunder & Rising Sun): Cabin Boy, Cutthroat, Jewelled Egg, Pilgrim, Tools, Daimyo, Litter, Rice, River Shrine, Root Cellar, Credit, Good Harvest
- **Dawn of an Era** (Rising Sun): Aristocrat, Change, Daimyo, Gold Mine, Imperial Envoy, Kitsune, Mountain Shrine, Ninja, Rice Broker, Ronin, Practice, Kind Emperor
- **Heading East** (Rising Sun): Alley, Artist, Craftsman, Fishmonger, Litter, Rice, River Shrine, Rustic Village, Samurai, Tea House, Progress
