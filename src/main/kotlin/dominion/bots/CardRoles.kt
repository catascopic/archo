package dominion.bots

import dominion.cards.ActingTroupe
import dominion.cards.BorderGuard
import dominion.cards.Experiment
import dominion.cards.Hideout
import dominion.cards.MountainVillage
import dominion.cards.Patron
import dominion.cards.Alchemist
import dominion.cards.Archive
import dominion.cards.BustlingVillage
import dominion.cards.ChariotRace
import dominion.cards.CityQuarter
import dominion.cards.Crown
import dominion.cards.Emporium
import dominion.cards.Encampment
import dominion.cards.Forum
import dominion.cards.Groundskeeper
import dominion.cards.Artificer
import dominion.cards.CaravanGuard
import dominion.cards.Dungeon
import dominion.cards.Guide
import dominion.cards.Patrician
import dominion.cards.Ratcatcher
import dominion.cards.Research
import dominion.cards.RoyalCarriage
import dominion.cards.Seer
import dominion.cards.Settlers
import dominion.cards.Transmogrify
import dominion.cards.LostCity
import dominion.cards.Magpie
import dominion.cards.Port
import dominion.cards.Raze
import dominion.cards.Storyteller
import dominion.cards.Apothecary
import dominion.cards.Apprentice
import dominion.cards.BanditCamp
import dominion.cards.Bazaar
import dominion.cards.BorderVillage
import dominion.cards.Caravan
import dominion.cards.Cartographer
import dominion.cards.Cellar
import dominion.cards.City
import dominion.cards.Crossroads
import dominion.cards.DameMolly
import dominion.cards.Familiar
import dominion.cards.Festival
import dominion.cards.FishingVillage
import dominion.cards.Forager
import dominion.cards.Fortress
import dominion.cards.GrandMarket
import dominion.cards.GreatHall
import dominion.cards.Harbinger
import dominion.cards.Haven
import dominion.cards.Highway
import dominion.cards.Inn
import dominion.cards.Ironmonger
import dominion.cards.JunkDealer
import dominion.cards.KingsCourt
import dominion.cards.Laboratory
import dominion.cards.Lighthouse
import dominion.cards.Lookout
import dominion.cards.Lurker
import dominion.cards.Madman
import dominion.cards.Page
import dominion.cards.TreasureHunter
import dominion.cards.Fugitive
import dominion.cards.Champion
import dominion.cards.Disciple
import dominion.cards.Market
import dominion.cards.MarketSquare
import dominion.cards.Merchant
import dominion.cards.Mill
import dominion.cards.MiningVillage
import dominion.cards.Minion
import dominion.cards.Mystic
import dominion.cards.NativeVillage
import dominion.cards.Necropolis
import dominion.cards.Oasis
import dominion.cards.Pawn
import dominion.cards.PearlDiver
import dominion.cards.Peddler
import dominion.cards.Poacher
import dominion.cards.Procession
import dominion.cards.Rats
import dominion.cards.Rebuild
import dominion.cards.RuinedVillage
import dominion.cards.Sage
import dominion.cards.Sailor
import dominion.cards.Scheme
import dominion.cards.Scout
import dominion.cards.ScryingPool
import dominion.cards.SeaChart
import dominion.cards.SecretPassage
import dominion.cards.Sentry
import dominion.cards.ShantyTown
import dominion.cards.SirBailey
import dominion.cards.SnowyVillage
import dominion.cards.Spy
import dominion.cards.ThroneRoom
import dominion.cards.TidePools
import dominion.cards.Trail
import dominion.cards.Treasury
import dominion.cards.University
import dominion.cards.Upgrade
import dominion.cards.Urchin
import dominion.cards.Vagrant
import dominion.cards.Villa
import dominion.cards.Village
import dominion.cards.WanderingMinstrel
import dominion.cards.Warehouse
import dominion.cards.Wheelwright
import dominion.cards.WishingWell
import dominion.cards.WorkersVillage
import dominion.game.Action
import dominion.game.CardDef
import dominion.game.Game
import dominion.game.Player

/** Actions the bots play first because they give +Actions (or, for Throne Room and King's Court, are usually worth it). */
internal val NON_TERMINALS: Set<CardDef> = setOf(
	Village, Festival, Market, Laboratory, Merchant, Cellar, Harbinger, Poacher, Sentry, ThroneRoom,
	ShantyTown, MiningVillage, Lurker, Mill, Upgrade, SecretPassage, WishingWell, Pawn, Minion,
	GreatHall, Scout, SnowyVillage, Spy, BorderVillage, Caravan, Haven,
	Bazaar, FishingVillage, NativeVillage, Lighthouse, Lookout, PearlDiver, Sailor, SeaChart, TidePools, Treasury, Warehouse,
	Peddler, GrandMarket, WorkersVillage, City, KingsCourt,
	Apothecary, ScryingPool, University, Alchemist, Familiar, Apprentice,
	Crossroads, Oasis, Scheme, Cartographer, Highway, Inn, Wheelwright, Trail,
	Forager, Ironmonger, JunkDealer, Mystic, Rebuild, Sage, Vagrant, WanderingMinstrel, Fortress, MarketSquare, Rats,
	Procession, BanditCamp, Urchin, Madman, Necropolis, RuinedVillage, DameMolly, SirBailey,
	Artificer, CaravanGuard, Dungeon, LostCity, Magpie, Port, Raze, Storyteller, Guide, Ratcatcher, RoyalCarriage, Transmogrify,
	Page, TreasureHunter, Fugitive, Champion,
	Archive, ChariotRace, CityQuarter, Crown, Forum, Groundskeeper,
	Encampment, Patrician, Emporium, Settlers, BustlingVillage, Villa,
	ActingTroupe, Experiment, Hideout, MountainVillage, Seer, Research, BorderGuard,
	Patron, // its Villager pays back the Action
)

/** Actions that play another Action several times, so they need one left in hand to be worth it. */
internal val THRONE_ROOMS: Set<CardDef> = setOf(ThroneRoom, KingsCourt, Procession, Disciple, Crown)

/** Actions that give +2 Actions or more, so they make room to play a terminal Action as well. */
internal val VILLAGES: Set<CardDef> = setOf(
	Village, Festival, ShantyTown, MiningVillage, SnowyVillage, BorderVillage, Bazaar, FishingVillage, NativeVillage,
	WorkersVillage, City, University, Crossroads, Inn, WanderingMinstrel, Fortress, BanditCamp, Madman, Necropolis,
	DameMolly, LostCity, Port, CityQuarter, Encampment, BustlingVillage, Villa,
	ActingTroupe, // its Villagers are spent for the Actions
	Hideout, MountainVillage,
)

/** What an Action does to the number of Actions a turn has left, which is what matters when buying it. */
internal enum class ActionRole {
	/** Uses up the Action that played it: Smithy, Militia. */
	TERMINAL,

	/** Replaces the Action that played it: Laboratory, Market. */
	CANTRIP,

	/** Leaves more Actions than it used: Village. */
	VILLAGE,
}

/**
 * Whether [player]'s deck has room for one more terminal Action: one per 10 cards, counting the
 * new one, plus one per village. Buying one (see `BalancedBuyRules`), or turning an Urchin into a
 * Mercenary.
 */
internal fun roomForAnotherTerminal(game: Game, player: Player): Boolean {
	val cards = game.cardsOf(player)
	val roles = cards.mapNotNull { actionRole(it.def) }
	return roles.count { it == ActionRole.TERMINAL } + 1 <= roles.count { it == ActionRole.VILLAGE } + (cards.size + 1) / 10
}

/**
 * The role of [card], or null if it isn't an Action. Throne Room (and King's Court) counts as terminal here: it
 * needs another Action to play, so each one is another card competing for Actions.
 */
internal fun actionRole(card: CardDef): ActionRole? = when {
	card !is Action -> null
	card in VILLAGES -> ActionRole.VILLAGE
	card in NON_TERMINALS && card !in THRONE_ROOMS -> ActionRole.CANTRIP
	else -> ActionRole.TERMINAL
}
