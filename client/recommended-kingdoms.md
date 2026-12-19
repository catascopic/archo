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
- Only kingdoms of the current editions are here, not the 1st edition ones.
- 123 kingdoms can be played now. 132 more are recommended with cards of sets the game doesn't have yet:
  they're listed at the end, with what each is missing.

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

## Dominion & Seaside

### Reach for Tomorrow

```
--exact --cards Artisan Cellar CouncilRoom Vassal Village Cutpurse Lookout Monkey SeaWitch TreasureMap
```

### Repetition

```
--exact --cards Festival Harbinger Militia Remodel Workshop Caravan Outpost Pirate SeaChart Treasury
```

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

## Dominion & Prosperity

### Biggest Money

```
--exact --cards Artisan Harbinger Laboratory Mine Moneylender Bank CrystalBall GrandMarket Mint Tiara --colonies
```

### The King's Army

```
--exact --cards Bureaucrat CouncilRoom Merchant Moat Village Collection Expand KingsCourt Rabble Vault --colonies
```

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

## Dominion & Adventures

### Level Up

```
--exact --cards Dungeon Gear Guide LostCity Miser Market Merchant Militia ThroneRoom Workshop Training
```

### Son of Size Distortion

```
--exact --cards Amulet Duplicate Giant Messenger TreasureTrove Bandit Bureaucrat Gardens Moneylender Witch Bonfire Raid
```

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

## Intrigue & Seaside

### A Star to Steer By

```
--exact --cards Courtier Diplomat SecretPassage Swindler WishingWell Bazaar Lookout Monkey TidePools TreasureMap
```

### Shore Patrol

```
--exact --cards Patrol Pawn Replace ShantyTown TradingPost Cutpurse Island Lighthouse SeaChart Wharf
```

## Intrigue & Alchemy

### Pools, Tools, and Fools

```
--exact --cards Apothecary Apprentice Golem ScryingPool Baron Ironworks Lurker Nobles TradingPost WishingWell
```

### Servants

```
--exact --cards Golem Possession ScryingPool Transmute Vineyard Conspirator Mill Minion Pawn Steward
```

## Intrigue & Prosperity

### Lucky Seven

```
--exact --cards Baron MiningVillage Patrol Upgrade WishingWell Bank Expand Forge KingsCourt Tiara --colonies
```

### Paths to Victory

```
--exact --cards Baron Farm Pawn ShantyTown Upgrade Bishop Collection Magnate Monument Peddler --colonies
```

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

## Intrigue & Dark Ages

### Invasion

```
--exact --cards Beggar Marauder Rogue Squire Urchin Diplomat Farm Swindler Torturer Upgrade --shelters
```

### Prophecy

```
--exact --cards Armory Ironmonger Mystic Rebuild Vagrant Baron Conspirator Nobles SecretPassage WishingWell --shelters
```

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

## Seaside & Alchemy

### Gummed Up

```
--exact --cards Apprentice Familiar Herbalist PhilosophersStone Vineyard Haven Sailor SeaChart SeaWitch Warehouse
```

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

## Seaside & Adventures

### Gifts and Mathoms

```
--exact --cards BridgeTroll CaravanGuard Hireling LostCity Messenger Blockade Haven Sailor Salvager Smugglers Expedition Quest
```

### Prince of Orange

```
--exact --cards Amulet Dungeon HauntedWoods Page SwampHag Astrolabe Caravan FishingVillage MerchantShip Sailor Mission
```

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

## Prosperity & Cornucopia & Guilds

### Detours

```
--exact --cards Farmhands HornofPlenty Jester Joust Remake Clerk CrystalBall Forge Hoard Magnate --colonies
```

## Prosperity & Hinterlands

### Instant Gratification

```
--exact --cards Berserker Cauldron Haggler Oasis Trail Bishop Expand Hoard Mint Watchtower --colonies
```

### Treasure Trove

```
--exact --cards Cauldron Develop FoolsGold GuardDog Inn Bank Clerk CrystalBall Monument Tiara --colonies
```

## Prosperity & Dark Ages

### Honor Among Thieves

```
--exact --cards BanditCamp Marauder Procession Rogue Squire Collection Forge Hoard Quarry Watchtower --colonies --shelters
```

### One Man's Trash

```
--exact --cards Counterfeit Forager MarketSquare Pillage Squire Anvil City CrystalBall Magnate WarChest --colonies --shelters
```

## Prosperity & Adventures

### Last Will and Monument

```
--exact --cards CoinoftheRealm Dungeon Messenger Port Relic Bishop Collection Magnate Monument Vault Inheritance --colonies
```

### Think Big

```
--exact --cards DistantLands Giant Hireling Miser Storyteller Expand Hoard KingsCourt Peddler WarChest Ball Ferry --colonies
```

## Prosperity & Empires

### Big Time

```
--exact --cards Capital GladiatorFortune PatricianEmporium RoyalBlacksmith Villa Bank Forge GrandMarket Investment Tiara Dominate Obelisk --setup Obelisk:GladiatorFortune --colonies
```

### Gilded Gates

```
--exact --cards ChariotRace CityQuarter EncampmentPlunder Groundskeeper WildHunt Anvil Collection Mint Peddler WarChest Basilica Palace --colonies
```

## Prosperity & Nocturne

### Day at the Races

```
--exact --cards BlessedVillage Cemetery Druid Tormentor TragicHero Anvil Bishop Clerk Peddler Watchtower --setup Druid:TheForestsGift,TheRiversGift,TheSwampsGift --colonies
```

### Treasures of the Night

```
--exact --cards Crypt Guardian NightWatchman Raider Vampire Charlatan CrystalBall Investment Tiara WarChest --colonies
```

## Cornucopia & Guilds alone

### Baking Contest

```
--exact --cards Baker Farrier Hamlet Herald HuntingParty Joust Menagerie Remake Shop Stonemason
```

### Misfortune

```
--exact --cards Advisor CandlestickMaker Carnival Fairgrounds Farmhands HornofPlenty Infirmary Jester MerchantGuild Soothsayer
```

## Cornucopia & Guilds & Hinterlands

### Blue Harvest

```
--exact --cards Farrier Ferryman Hamlet HornofPlenty Joust FoolsGold Trail Tunnel Weaver WitchsHut --setup Ferryman:GuardDog
```

### Exchanges

```
--exact --cards Butcher Herald Soothsayer Stonemason YoungWitch BorderVillage Cauldron Develop Stables Trader --setup Bane:Oasis
```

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

## Cornucopia & Guilds & Empires

### Cash Flow

```
--exact --cards Baker Carnival Herald Infirmary Soothsayer Castles CityQuarter Engineer GladiatorFortune RoyalBlacksmith Baths MountainPass
```

### Zookeepers

```
--exact --cards Ferryman Jester Menagerie Remake Shop Groundskeeper Overlord Sacrifice SettlersBustlingVillage WildHunt Annex Colonnade --setup Ferryman:Villa
```

## Cornucopia & Guilds & Nocturne

### Happy Chaos

```
--exact --cards Carnival Infirmary Jester Shop YoungWitch BlessedVillage Changeling FaithfulHound SacredGrove SecretCave --setup Bane:Leprechaun
```

### The Endless Fair

```
--exact --cards Baker Carnival Fairgrounds Farmhands MerchantGuild DevilsWorkshop Exorcist Monastery Pixie Shepherd
```

## Hinterlands alone

### Bargains

```
--exact --cards BorderVillage Cauldron FoolsGold Haggler Highway Scheme Souk Trader Trail Wheelwright
```

### Introduction

```
--exact --cards Cartographer Crossroads Develop JackofAllTrades Margrave Nomads Oasis SpiceMerchant Stables Weaver
```

## Hinterlands & Dark Ages

### Expeditions

```
--exact --cards Altar Catacombs Ironmonger PoorHouse Storeroom Highway Nomads Oasis Scheme SpiceMerchant --shelters
```

### Far From Home

```
--exact --cards Catacombs Count Feodum Fortress WanderingMinstrel Cartographer Develop FoolsGold Weaver WitchsHut --shelters
```

## Hinterlands & Adventures

### Journeys

```
--exact --cards BridgeTroll DistantLands Giant Guide Ranger Cartographer Crossroads Highway Inn Trail Expedition Inheritance
```

### Traders and Raiders

```
--exact --cards HauntedWoods LostCity Page Port WineMerchant Berserker GuardDog Haggler SpiceMerchant Trader Raid
```

## Hinterlands & Empires

### Expansion

```
--exact --cards Castles Charm EncampmentPlunder Engineer Legionary Farmland Oasis SpiceMerchant Stables Tunnel Battlefield Fountain
```

### Simple Plans

```
--exact --cards CatapultRocks Enchantress Forum PatricianEmporium Villa BorderVillage Cauldron Haggler Stables Wheelwright Donate Labyrinth
```

## Hinterlands & Nocturne

### Counting Sheep

```
--exact --cards Crossroads Farmland Oasis Tunnel Weaver Crypt Leprechaun Pooka SecretCave Shepherd
```

### Search Party

```
--exact --cards Cartographer Inn Oasis Scheme Souk Cobbler Conclave Druid FaithfulHound Werewolf --setup Druid:TheMountainsGift,TheSkysGift,TheSunsGift
```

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
- **Free Shipping** (Seaside & Renaissance): Acting Troupe, Cargo Ship, Lackeys, Research, Spices, Innovation
- **Innsmouth** (Seaside & Menagerie): Animal Fair, Barge, Coven, Groom, Sheepdog, Invest, Way of the Goat
- **Ruritania** (Seaside & Menagerie): Bounty Hunter, Cavalry, Falconer, Sleigh, Village Green, Alliance, Way of the Monkey
- **Forward Thinking** (Seaside & Allies): Guildmaster, Highwayman, Odysseys, Royal Galley, Sentinel, Cave Dwellers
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
- **Limited Time Offer** (Prosperity & Menagerie): Destrier, Displace, Fisherman, Supplies, Wayfarer, Desperation, Way of the Frog
- **Otter Chaos** (Prosperity & Menagerie): Animal Fair, Camel Train, Hunting Lodge, Mastermind, Paddock, Reap, Way of the Otter
- **Bank of Toadies** (Prosperity & Allies): Broker, Marquis, Odysseys, Sycophant, Town, League of Bankers
- **Inventing Mania** (Prosperity & Allies): Augurs, Bauble, Capital City, Carpenter, Importer, Family of Inventors
- **Buying Happiness** (Prosperity & Plunder): Cage, Mining Road, Pendant, Stowaway, Swamp Shacks, Looting, Trait for Magnate: Fawning
- **Pretty Trinkets** (Prosperity & Plunder): Figurine, Jewelled Egg, King's Cache, Rope, Silver Mine, Trait for Rope: Fated
- **Autumn Harvest** (Prosperity & Rising Sun): Aristocrat, Change, Imperial Envoy, Ninja, Rustic Village, Continue, Good Harvest
- **River Trade** (Prosperity & Rising Sun): Craftsman, Litter, River Shrine, Riverboat, Root Cellar, Card for Riverboat: City, Flourishing Trade
- **Combo Corner** (Cornucopia & Guilds & Renaissance): Ducat, Experiment, Hideout, Sculptor, Seer, Mountain Village, Canal
- **Filling the Coffers** (Cornucopia & Guilds & Renaissance): Priest, Recruiter, Spices, Swashbuckler, Treasurer, City Gate, Star Chart
- **Living in Exile** (Cornucopia & Guilds & Menagerie): Gatekeeper, Hostelry, Livery, Scrap, Stockpile, Enclave, Way of the Mule
- **Thrill of the Hunt** (Cornucopia & Guilds & Menagerie): Black Cat, Bounty Hunter, Camel Train, Mastermind, Village Green, Pursue, Way of the Rat
- **Forest Scouts** (Cornucopia & Guilds & Allies): Augurs, Emissary, Innkeeper, Royal Galley, Sentinel, Forest Dwellers
- **Huge Collections** (Cornucopia & Guilds & Allies): Clashes, Contract, Forts, Galleria, Sentinel, Woodworkers' Guild
- **Of Heralds and Hunters** (Cornucopia & Guilds & Plunder): Cabin Boy, Flagship, Fortune Hunter, Pendant, Pickaxe, Trait for Fortune Hunter: Inspiring
- **From the Shadows** (Cornucopia & Guilds & Rising Sun): Alley, Artist, Fishmonger, Poet, Tanuki, Gather, Rapid Expansion
- **Winter Solstice** (Cornucopia & Guilds & Rising Sun): Change, Daimyo, Gold Mine, Snake Witch, Tea House, Harsh Winter
- **A Penny Saved** (Hinterlands & Renaissance): Ducat, Patron, Scepter, Seer, Swashbuckler, Barracks, Guildhall
- **Sweetened Deals** (Hinterlands & Renaissance): Flag Bearer, Lackeys, Mountain Village, Silk Merchant, Spices, Silos
- **Big Blue** (Hinterlands & Menagerie): Black Cat, Falconer, Sheepdog, Sleigh, Village Green, Banish, Way of the Turtle
- **Intersection** (Hinterlands & Menagerie): Cardinal, Hostelry, Livery, Mastermind, Supplies, Card for Mouse: Crossroads, Gamble, Way of the Mouse
- **Longest Tunnel** (Hinterlands & Allies): Bauble, Capital City, Carpenter, Contract, Innkeeper, Fellowship of Scribes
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
