/*
 * Copyright (C) 2026 Marcus Hirt
 *
 * This software is free:
 *
 * Redistribution and use in source and binary forms, with or without
 * modification, are permitted provided that the following conditions
 * are met:
 *
 * 1. Redistributions of source code must retain the above copyright
 *    notice, this list of conditions and the following disclaimer.
 * 2. Redistributions in binary form must reproduce the above copyright
 *    notice, this list of conditions and the following disclaimer in the
 *    documentation and/or other materials provided with the distribution.
 * 3. The name of the author may not be used to endorse or promote products
 *    derived from this software without specific prior written permission.
 *
 * THIS SOFTWARE IS PROVIDED BY THE AUTHOR ``AS IS'' AND ANY EXPRESSED OR
 * IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE IMPLIED WARRANTIES
 * OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE DISCLAIMED.
 * IN NO EVENT SHALL THE AUTHOR BE LIABLE FOR ANY DIRECT, INDIRECT,
 * INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT
 * NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE,
 * DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY
 * THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT
 * (INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE OF
 * THIS SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
 */
package se.hirt.mcp.rpg.campaign;

import se.hirt.mcp.rpg.character.Biography;
import se.hirt.mcp.rpg.character.CharacterService;
import se.hirt.mcp.rpg.character.DeepMerge;
import se.hirt.mcp.rpg.character.Origins;
import se.hirt.mcp.rpg.choice.CampaignImportMode;
import se.hirt.mcp.rpg.choice.Described;
import se.hirt.mcp.rpg.choice.Option;
import se.hirt.mcp.rpg.content.RulesData;
import se.hirt.mcp.rpg.harness.Harness;
import se.hirt.mcp.rpg.magic.SpellService;
import se.hirt.mcp.rpg.maps.AssetService;
import se.hirt.mcp.rpg.narrative.NarrativeService;
import se.hirt.mcp.rpg.party.PartyService;
import se.hirt.mcp.rpg.persistence.Database;
import se.hirt.mcp.rpg.persistence.Row;
import se.hirt.mcp.rpg.persistence.Tx;
import se.hirt.mcp.rpg.protocol.Json;
import se.hirt.mcp.rpg.protocol.Ref;
import se.hirt.mcp.rpg.protocol.RpgException;
import se.hirt.mcp.rpg.rules.Money;
import se.hirt.mcp.rpg.rules.RestService;
import se.hirt.mcp.rpg.rules.Rules;
import se.hirt.mcp.rpg.session.Calendar;
import se.hirt.mcp.rpg.session.ChronicleService;
import se.hirt.mcp.rpg.session.GameTime;
import se.hirt.mcp.rpg.session.SessionService;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Cross-campaign import and post-import redaction during campaign setup (and narrative/history
 * redaction in the new campaign).
 * <p>
 * Supports three import scopes:
 * <ul>
 * <li>{@code CHARACTER} — copy a single character (levels, classes, traits, spells, resources,
 * carried/custom items, money and biography/wants) into a new campaign.</li>
 * <li>{@code CHARACTERS} — copy a set of characters together with their shared pairwise
 * relationships.</li>
 * <li>{@code WORLD} — copy another campaign's world geography, vector {@code world_map} sheets,
 * tactical scenes/assets, custom content, inhabitants, relationships, factions, economy and
 * ledger/chronicle history while superseding the old campaign's unfinished story beats, director
 * seeds and open quests so the narrator authors a brand-new epic adventure loop.</li>
 * </ul>
 */
public final class CampaignImportService {

	private static final Set<String> MODES = Set.of("CHARACTER", "CHARACTERS", "WORLD");
	private static final Set<String> OPTION_KEYS = Set.of("include_relationships", "include_inventory", "include_party",
			"include_history", "include_factions", "include_economy", "include_maps", "keep_open_quests");
	private static final Set<String> REDACTION_KEYS = Set.of("remove_events", "remove_events_matching", "edit_events",
			"remove_chronicles", "clear_chronicles", "edit_chronicles", "add_chronicles", "retire_themes",
			"resolved_lore", "remove_relationships", "clear_relationships_for", "clear_all_relationships",
			"edit_relationships", "remove_characters", "edit_characters", "remove_factions", "edit_factions",
			"remove_quests", "edit_quests", "remove_world_events", "edit_world_events", "remove_locations",
			"edit_locations");
	private static final Set<String> INTIMATE_RELATIONSHIP_KEYS = Set.of("intimacy", "intimate", "sexual", "in_bed",
			"voice_in_bed");

	private static final Pattern TYPED_REF_TOKEN = Pattern.compile(
			"(?i)\\b(character|location|connection|content|want|inventory|event|chronicle|quest|faction|story_beat|seed|world_event|account|cash_flow|atlas|preparation|map|asset|sheet|patrol):([1-9][0-9]{0,17})\\b");

	private final Database db;
	private final RulesData rules;
	private final AssetService assets;
	private final CampaignService campaigns;

	public CampaignImportService(Database db, RulesData rules, AssetService assets, CampaignService campaigns) {
		this.db = db;
		this.rules = rules;
		this.assets = assets;
		this.campaigns = campaigns;
	}

	// ── IMPORT_OPTIONS (read) ──────────────────────────────────────────

	public Map<String, Object> importOptions(String campaignRef, String sourceCampaignRef) {
		return db.read(tx -> {
			Row target = Harness.campaign(tx, campaignRef);
			var out = new LinkedHashMap<String, Object>();
			out.put("campaign", Ref.of(Ref.CAMPAIGN, target.id()));
			out.put("modes", Described.options(CampaignImportMode.class).stream().map(Option::toMap).toList());
			if (sourceCampaignRef == null || sourceCampaignRef.isBlank()) {
				out.put("available_campaigns", listImportableCampaigns(tx, target.id()));
				out.put("meta", Harness.meta(target, null));
				return out;
			}
			Row source = requireSourceCampaign(tx, target, sourceCampaignRef);
			long srcId = source.id();
			var srcSummary = CampaignService.summary(tx, source);
			tx.queryOne("SELECT seq FROM game_clock WHERE campaign_id = ?", srcId).ifPresent(
					c -> srcSummary.put("game_time", GameTime.toMap(c.lng("seq"), Calendar.forCampaign(source))));
			srcSummary.put("house_rules", SessionService.houseRules(source));
			out.put("source_campaign", srcSummary);

			boolean targetAllowsIntimacy = tx
					.queryOne("SELECT content_profile FROM policy_state WHERE campaign_id = ?", target.id())
					.map(r -> r.isNull("content_profile") || "PEGI_18".equals(r.str("content_profile"))).orElse(true);
			Set<Long> partyCharIds = new LinkedHashSet<>();
			var party = new ArrayList<Map<String, Object>>();
			Long srcPcId = tx
					.queryOne("SELECT character_id FROM player_control_assignment WHERE campaign_id = ? AND active = 1",
							srcId)
					.map(r -> r.lng("character_id")).orElse(null);
			for (Row m : tx.query("SELECT m.state AS membership_state, c.* FROM party_membership m "
					+ "JOIN character c ON c.id = m.character_id "
					+ "WHERE m.campaign_id = ? AND c.lifecycle = 'ACTIVE' "
					+ "AND m.id = (SELECT MAX(x.id) FROM party_membership x WHERE x.character_id = m.character_id) "
					+ "ORDER BY CASE WHEN m.state IN ('ACTIVE','SEPARATED','GUEST') THEN 0 ELSE 1 END, m.id", srcId)) {
				partyCharIds.add(m.id());
				var cm = characterBrief(tx, m, targetAllowsIntimacy);
				cm.put("membership", m.str("membership_state"));
				cm.put("player_controlled", Objects.equals(srcPcId, m.id()));
				party.add(cm);
			}
			out.put("party", party);

			var others = new ArrayList<Map<String, Object>>();
			for (Row c : tx.query(
					"SELECT * FROM character WHERE campaign_id = ? AND lifecycle = 'ACTIVE' ORDER BY id LIMIT 60",
					srcId)) {
				if (!partyCharIds.contains(c.id())) {
					others.add(characterBrief(tx, c, targetAllowsIntimacy));
				}
			}
			out.put("characters", others);

			var world = new LinkedHashMap<String, Object>();
			world.put("locations_count", tx.count("SELECT COUNT(*) FROM location WHERE campaign_id = ?", srcId));
			world.put("locations", tx.query("SELECT * FROM location WHERE campaign_id = ? ORDER BY id LIMIT 40", srcId)
					.stream().map(l -> {
						var lm = new LinkedHashMap<String, Object>();
						lm.put("ref", Ref.of(Ref.LOCATION, l.id()));
						lm.put("name", l.str("name"));
						lm.put("kind", l.str("kind"));
						if (!l.isNull("parent_id")) {
							lm.put("parent", Ref.of(Ref.LOCATION, l.lng("parent_id")));
						}
						return lm;
					}).toList());
			world.put("world_sheets",
					tx.query("SELECT * FROM world_sheet WHERE campaign_id = ? ORDER BY id", srcId).stream().map(s -> {
						var sm = new LinkedHashMap<String, Object>();
						sm.put("sheet", Ref.of(Ref.SHEET, s.id()));
						sm.put("location_ref", Ref.of(Ref.LOCATION, s.lng("location_id")));
						sm.put("scale", s.str("scale"));
						sm.put("title", s.map("title_json").getOrDefault("text", ""));
						sm.put("status", s.str("status"));
						return sm;
					}).toList());
			world.put("tactical_maps_count", tx.count("SELECT COUNT(*) FROM map_scene WHERE campaign_id = ?", srcId));
			world.put("factions", tx.query("SELECT id, name FROM faction WHERE campaign_id = ? ORDER BY id", srcId)
					.stream().map(f -> Map.of("ref", "faction:" + f.id(), "name", f.str("name"))).toList());
			world.put("accounts",
					tx.query("SELECT id, name, owner_kind FROM account WHERE campaign_id = ? ORDER BY id", srcId)
							.stream().map(a -> Map.of("ref", "account:" + a.id(), "name", a.str("name"), "owner_kind",
									a.str("owner_kind")))
							.toList());
			world.put("cash_flows", tx.query(
					"SELECT id, name, kind, from_ref, to_ref, active FROM cash_flow WHERE campaign_id = ? ORDER BY id",
					srcId).stream().map(cf -> {
						var cfm = new LinkedHashMap<String, Object>();
						cfm.put("ref", "cash_flow:" + cf.id());
						cfm.put("name", cf.str("name"));
						cfm.put("kind", cf.str("kind"));
						if (!cf.isNull("from_ref")) {
							cfm.put("from", cf.str("from_ref"));
						}
						if (!cf.isNull("to_ref")) {
							cfm.put("to", cf.str("to_ref"));
						}
						cfm.put("active", cf.bool("active"));
						return cfm;
					}).toList());
			world.put("quests", tx.query("SELECT id, title, status FROM quest WHERE campaign_id = ? ORDER BY id", srcId)
					.stream()
					.map(q -> Map.of("ref", "quest:" + q.id(), "title", q.str("title"), "status", q.str("status")))
					.toList());
			world.put("world_events",
					tx.query("SELECT id, title FROM world_event WHERE campaign_id = ? ORDER BY id", srcId).stream()
							.map(we -> Map.of("ref", "world_event:" + we.id(), "title", we.str("title"))).toList());
			world.put("events_count", tx.count("SELECT COUNT(*) FROM event WHERE campaign_id = ?", srcId));
			world.put("chronicles",
					tx.query("SELECT * FROM chronicle WHERE campaign_id = ? AND superseded = 0 ORDER BY id", srcId)
							.stream().map(ch -> {
								var cm = new LinkedHashMap<String, Object>();
								cm.put("ref", "chronicle:" + ch.id());
								cm.put("kind", ch.str("kind"));
								cm.put("title", ch.str("title"));
								cm.put("covers", ch.str("from_time") + " to " + ch.str("to_time"));
								return cm;
							}).toList());
			world.put("relationships", tx.query("SELECT r.*, a.name AS from_name, b.name AS to_name "
					+ "FROM relationship r JOIN character a ON a.id = r.from_character_id "
					+ "JOIN character b ON b.id = r.to_character_id WHERE r.campaign_id = ? ORDER BY r.id LIMIT 50",
					srcId).stream().map(r -> {
						var rm = new LinkedHashMap<String, Object>();
						rm.put("from", Ref.of(Ref.CHARACTER, r.lng("from_character_id")));
						rm.put("from_name", r.str("from_name"));
						rm.put("to", Ref.of(Ref.CHARACTER, r.lng("to_character_id")));
						rm.put("to_name", r.str("to_name"));
						rm.put("summary", r.str("summary"));
						rm.put("dimensions", r.isNull("dimensions_json") ? Map.of() : r.map("dimensions_json"));
						return rm;
					}).toList());
			out.put("world", world);
			out.put("meta", Harness.meta(target, null));
			return out;
		});
	}

	static List<Map<String, Object>> listImportableCampaigns(Tx tx, long excludeCampaignId) {
		List<Row> rows = tx.query("SELECT * FROM campaign WHERE id <> ? AND status <> 'SETUP' ORDER BY id DESC",
				excludeCampaignId);
		var out = new ArrayList<Map<String, Object>>(rows.size());
		for (Row c : rows) {
			var m = CampaignService.summary(tx, c);
			tx.queryOne("SELECT seq FROM game_clock WHERE campaign_id = ?", c.id())
					.ifPresent(clock -> m.put("game_time", GameTime.render(clock.lng("seq"))));
			m.put("character_count",
					tx.count("SELECT COUNT(*) FROM character WHERE campaign_id = ? AND lifecycle = 'ACTIVE'", c.id()));
			m.put("location_count", tx.count("SELECT COUNT(*) FROM location WHERE campaign_id = ?", c.id()));
			m.put("world_sheet_count", tx.count("SELECT COUNT(*) FROM world_sheet WHERE campaign_id = ?", c.id()));
			m.put("event_count", tx.count("SELECT COUNT(*) FROM event WHERE campaign_id = ?", c.id()));
			out.add(m);
		}
		return out;
	}

	private Map<String, Object> characterBrief(Tx tx, Row c, boolean includeIntimateWants) {
		var m = new LinkedHashMap<String, Object>();
		m.put("ref", Ref.of(Ref.CHARACTER, c.id()));
		m.put("name", c.str("name"));
		if (!c.isNull("species_ref")) {
			m.put("species",
					rules.find(c.str("species_ref")).map(RulesData.Definition::name).orElse(c.str("species_ref")));
		}
		List<Row> classes = tx.query("SELECT * FROM character_class WHERE character_id = ? ORDER BY id", c.id());
		int level = classes.stream().mapToInt(r -> r.intOr("level", 1)).sum();
		if (!classes.isEmpty()) {
			m.put("level", level);
			m.put("classes", classes.stream()
					.map(r -> rules.find(r.str("class_ref")).map(RulesData.Definition::name).orElse(r.str("class_ref"))
							+ " " + r.lng("level"))
					.toList());
		}
		m.put("life_state", c.str("life_state"));
		if (!c.isNull("location_id")) {
			tx.find("location", c.lng("location_id"))
					.ifPresent(l -> m.put("location", Ref.of(Ref.LOCATION, l.id()) + " (" + l.str("name") + ")"));
		}
		List<Map<String, Object>> openWants = Biography.openWants(tx, c);
		if (!openWants.isEmpty()) {
			m.put("open_wants", openWants);
		}
		if (includeIntimateWants) {
			List<Map<String, Object>> openIntimate = Biography.openIntimateWants(tx, c);
			if (!openIntimate.isEmpty()) {
				m.put("open_intimate_wants", openIntimate);
			}
		}
		return m;
	}

	// ── IMPORT (mutating, setup-only) ──────────────────────────────────

	@SuppressWarnings("unchecked")
	public Map<String, Object> importMaterial(
		String operationId, String campaignRef, Long expectedRevision, Map<String, Object> params) {
		long dstId = Ref.id(campaignRef, Ref.CAMPAIGN);
		var args = new LinkedHashMap<String, Object>();
		args.put("campaign", campaignRef);
		args.put("params", params);
		return db.mutate(Database.Mutation.of("import_campaign_material", dstId, operationId, "PLAYER", args), tx -> {
			Row target = Harness.requireMutation(tx, campaignRef, "import_campaign_material");
			Harness.requireRevision(target, "Campaign", expectedRevision);
			if (params == null || params.isEmpty()) {
				throw RpgException
						.invalidArgument("Provide source_campaign and mode (CHARACTER, CHARACTERS or WORLD).");
			}
			String sourceRef = str(params, "source_campaign");
			if (sourceRef == null) {
				throw RpgException.invalidArgument("source_campaign (e.g. 'campaign:1') is required.");
			}
			Row source = requireSourceCampaign(tx, target, sourceRef);
			long srcId = source.id();
			if (!Objects.equals(source.str("ruleset_namespace"), target.str("ruleset_namespace"))) {
				throw RpgException.invalidArgument("Source campaign uses ruleset '" + source.str("ruleset_namespace")
						+ "', which does not match target ruleset '" + target.str("ruleset_namespace") + "'.");
			}

			String mode = str(params, "mode");
			if (mode == null) {
				throw RpgException.invalidArgument("mode is required: CHARACTER, CHARACTERS or WORLD.");
			}
			mode = mode.toUpperCase(Locale.ROOT);
			if (!MODES.contains(mode)) {
				throw RpgException.invalidArgument("mode must be one of " + MODES + "; got '" + mode + "'.");
			}

			Map<String, Object> options = params.get("options") instanceof Map<?, ?> om
					? new LinkedHashMap<>((Map<String, Object>) om) : Map.of();
			for (String ok : options.keySet()) {
				if (!OPTION_KEYS.contains(ok)) {
					throw RpgException
							.invalidArgument("Unknown import option '" + ok + "'; known: " + OPTION_KEYS + ".");
				}
			}
			boolean worldMode = "WORLD".equals(mode);
			boolean includeRelationships = optBool(options, "include_relationships", true);
			boolean includeInventory = optBool(options, "include_inventory", true);
			boolean includeParty = optBool(options, "include_party", true);
			boolean includeHistory = optBool(options, "include_history", worldMode);
			boolean includeFactions = optBool(options, "include_factions", worldMode);
			boolean includeEconomy = optBool(options, "include_economy", worldMode);
			boolean includeMaps = optBool(options, "include_maps", worldMode);
			boolean keepOpenQuests = optBool(options, "keep_open_quests", false);

			Row draftRow = CampaignService.draftRow(tx, dstId);
			SetupDraft draft = new SetupDraft(draftRow.map("payload_json"));
			Map<String, Object> importSec = draft.section("import");
			if (worldMode && importSec != null && Boolean.TRUE.equals(importSec.get("world_imported"))) {
				throw RpgException.conflict("A world has already been imported into " + campaignRef + ".");
			}

			List<String> requestedCharRefs = stringList(params.get("characters"));
			if ("CHARACTER".equals(mode) && requestedCharRefs.size() != 1) {
				throw RpgException.invalidArgument(
						"mode CHARACTER requires exactly 1 entry in 'characters' (e.g. ['character:1']).");
			}
			if ("CHARACTERS".equals(mode) && requestedCharRefs.isEmpty()) {
				throw RpgException.invalidArgument(
						"mode CHARACTERS requires at least 1 entry in 'characters' (e.g. ['character:1', 'character:2']).");
			}

			Set<Long> selectedCharIds = new LinkedHashSet<>();
			for (String cref : requestedCharRefs) {
				Row sc = CharacterService.character(tx, srcId, cref);
				if ("DRAFT".equals(sc.str("lifecycle")) || "ARCHIVED".equals(sc.str("lifecycle"))) {
					throw RpgException
							.invalidArgument(cref + " is " + sc.str("lifecycle") + " and cannot be imported.");
				}
				selectedCharIds.add(sc.id());
			}

			String explicitPcRef = str(params, "player_character");
			boolean playerControlled = params.get("player_controlled") instanceof Boolean b ? b : !worldMode;
			Long selectedPcSrcId = null;
			if (explicitPcRef != null) {
				Row pcRow = CharacterService.character(tx, srcId, explicitPcRef);
				selectedPcSrcId = pcRow.id();
				selectedCharIds.add(selectedPcSrcId);
			} else if (playerControlled && !selectedCharIds.isEmpty()) {
				selectedPcSrcId = selectedCharIds.iterator().next();
			}

			if (selectedPcSrcId != null) {
				Row srcPc = tx.get("character", selectedPcSrcId);
				if ("DEAD".equals(srcPc.str("life_state"))) {
					throw RpgException.invalidArgument("Imported player_character "
							+ Ref.of(Ref.CHARACTER, selectedPcSrcId)
							+ " is DEAD; revive them via REDACT first or import without setting them as player_character.");
				}
				if (tx.count("SELECT COUNT(*) FROM character_class WHERE character_id = ?", selectedPcSrcId) == 0) {
					throw RpgException
							.invalidArgument("Imported player_character " + Ref.of(Ref.CHARACTER, selectedPcSrcId)
									+ " has no character class and cannot serve as the primary player character.");
				}
				if (draft.playerCharacterId() != null && tx.find("character", draft.playerCharacterId())
						.map(r -> !"ARCHIVED".equals(r.str("lifecycle"))).orElse(false)) {
					throw RpgException.conflict(
							"Setup already has a player_character (" + Ref.of(Ref.CHARACTER, draft.playerCharacterId())
									+ "); pass player_controlled=false or archive/replace it first.");
				}
			}

			Set<Long> selectedPartySrcIds = new LinkedHashSet<>();
			if (params.get("party_characters") != null) {
				for (String pref : stringList(params.get("party_characters"))) {
					Row pr = CharacterService.character(tx, srcId, pref);
					if (!Objects.equals(pr.id(), selectedPcSrcId)) {
						selectedPartySrcIds.add(pr.id());
						selectedCharIds.add(pr.id());
					}
				}
			} else if ("CHARACTERS".equals(mode)) {
				for (Long cid : selectedCharIds) {
					if (!Objects.equals(cid, selectedPcSrcId)) {
						selectedPartySrcIds.add(cid);
					}
				}
			} else if (worldMode && selectedPcSrcId != null && includeParty) {
				for (Row pm : tx.query(
						"SELECT m.character_id FROM party_membership m " + "JOIN character c ON c.id = m.character_id "
								+ "WHERE m.campaign_id = ? AND m.state IN ('ACTIVE','SEPARATED','GUEST') "
								+ "AND c.lifecycle = 'ACTIVE' AND c.life_state <> 'DEAD' ORDER BY m.id",
						srcId)) {
					long cid = pm.lng("character_id");
					if (!Objects.equals(cid, selectedPcSrcId)) {
						selectedPartySrcIds.add(cid);
					}
				}
			}

			// Intimate material is copied unless the target campaign has already committed to a profile below PEGI_18
			boolean pegi18Allowed = draft.profile() == null || "PEGI_18".equals(draft.profile());

			RefRemapper remapper = new RefRemapper(tx, srcId);
			var counts = new LinkedHashMap<String, Object>();
			long srcClockSeq = tx.queryOne("SELECT seq FROM game_clock WHERE campaign_id = ?", srcId)
					.map(r -> r.lng("seq")).orElse(8 * 60L);
			int srcSecondOffset = tx.queryOne("SELECT second_offset FROM game_clock WHERE campaign_id = ?", srcId)
					.map(r -> r.intOr("second_offset", 0)).orElse(0);

			if (worldMode) {
				counts.put("custom_content", copyCustomContent(tx, srcId, dstId, null, remapper));
				counts.put("locations", copyLocationsAndConnections(tx, srcId, dstId, remapper));
				if (includeMaps) {
					counts.put("map_assets", copyMapAssets(tx, srcId, dstId, remapper));
					counts.put("tactical_maps", copyAtlasesPreparationsAndScenes(tx, srcId, dstId, remapper));
				}
				counts.put("characters", copyCharacters(tx, srcId, dstId, null, selectedPcSrcId, selectedPartySrcIds,
						true, includeInventory, pegi18Allowed, remapper));
				if (includeHistory) {
					counts.put("events", copyEvents(tx, srcId, dstId, null, remapper));
					counts.put("chronicles", copyChronicles(tx, srcId, dstId, remapper));
				}
				finalizeCharacterBiographies(tx, srcId, remapper, pegi18Allowed);
				copyLocationInventory(tx, srcId, dstId, remapper);
				copyPartyMembershipHistory(tx, srcId, dstId, srcClockSeq, remapper);
				if (includeRelationships) {
					counts.put("relationships", copyRelationships(tx, srcId, dstId, null, pegi18Allowed, remapper));
				}
				if (includeFactions) {
					counts.put("factions", copyFactions(tx, srcId, dstId, remapper));
				}
				counts.putAll(copyNarrativeAndSupersedeOldLoop(tx, srcId, dstId, keepOpenQuests, remapper));
				if (includeMaps) {
					counts.put("world_sheets", copyWorldSheetsAndLocationFacts(tx, srcId, dstId, remapper));
					counts.put("patrols", copyPatrolPlans(tx, srcId, dstId, remapper));
				}
				if (includeEconomy) {
					counts.put("accounts", copyAccountsAndCashFlows(tx, srcId, dstId, remapper));
				}
				// Carry forward calendar & house rules when not yet set on target
				var campUpdates = new LinkedHashMap<String, Object>();
				if (target.isNull("calendar_json") && !source.isNull("calendar_json")) {
					campUpdates.put("calendar_json", source.str("calendar_json"));
				}
				if (target.isNull("house_rules_json") && !source.isNull("house_rules_json")) {
					campUpdates.put("house_rules_json", source.str("house_rules_json"));
				}
				if (!campUpdates.isEmpty()) {
					tx.update("campaign", dstId, campUpdates);
				}
			} else {
				Set<Long> neededCustomIds = collectCharacterCustomContent(tx, selectedCharIds, includeInventory);
				if (!neededCustomIds.isEmpty()) {
					counts.put("custom_content", copyCustomContent(tx, srcId, dstId, neededCustomIds, remapper));
				}
				counts.put("characters", copyCharacters(tx, srcId, dstId, selectedCharIds, selectedPcSrcId,
						selectedPartySrcIds, false, includeInventory, pegi18Allowed, remapper));
				if (includeHistory) {
					counts.put("events", copyEvents(tx, srcId, dstId, selectedCharIds, remapper));
				}
				finalizeCharacterBiographies(tx, srcId, remapper, pegi18Allowed);
				if (includeRelationships && selectedCharIds.size() >= 2) {
					counts.put("relationships",
							copyRelationships(tx, srcId, dstId, selectedCharIds, pegi18Allowed, remapper));
				}
			}

			// Update setup draft with imported bindings
			Map<String, Object> imp = draft.sectionOrCreate("import");
			imp.put("mode", mode);
			imp.put("source_campaign", Ref.of(Ref.CAMPAIGN, srcId));
			imp.put("source_title", source.str("title"));
			if (worldMode) {
				imp.put("world_imported", true);
				imp.put("source_clock_seq", srcClockSeq);
				imp.put("source_second_offset", srcSecondOffset);
				if (!source.isNull("current_location_id")) {
					Long mappedOpening = remapper.mapId("location", source.lng("current_location_id"));
					if (mappedOpening != null) {
						imp.put("source_location", Ref.of(Ref.LOCATION, mappedOpening));
					}
				}
			}
			List<String> partyRefs = imp.get("party_characters") instanceof List<?> existingParty
					? new ArrayList<>(existingParty.stream().map(Object::toString).toList()) : new ArrayList<>();
			for (Long srcPartyId : selectedPartySrcIds) {
				Long newPartyId = remapper.mapId("character", srcPartyId);
				if (newPartyId != null) {
					String pref = Ref.of(Ref.CHARACTER, newPartyId);
					if (!partyRefs.contains(pref)) {
						partyRefs.add(pref);
					}
				}
			}
			imp.put("party_characters", partyRefs);
			List<String> importedChars = imp.get("imported_characters") instanceof List<?> existingChars
					? new ArrayList<>(existingChars.stream().map(Object::toString).toList()) : new ArrayList<>();
			for (Long newCid : remapper.mapOf("character").values()) {
				String cref = Ref.of(Ref.CHARACTER, newCid);
				if (!importedChars.contains(cref)) {
					importedChars.add(cref);
				}
			}
			imp.put("imported_characters", importedChars);
			imp.put("redactions_reviewed", false);

			String newPcRef = null;
			if (selectedPcSrcId != null) {
				Long newPcId = remapper.mapId("character", selectedPcSrcId);
				if (newPcId != null) {
					newPcRef = Ref.of(Ref.CHARACTER, newPcId);
					draft.payload().put("player_character", newPcRef);
				}
			}

			tx.update("campaign_setup_draft", draftRow.id(),
					Map.of("payload_json", Json.write(draft.payload()), "revision", draftRow.lng("revision") + 1));
			Row latestTarget = tx.get("campaign", dstId);
			long nextRev = latestTarget.lng("revision") + 1;
			tx.update("campaign", dstId,
					Map.of("harness_state", draft.deriveState(tx, dstId).name(), "revision", nextRev));
			tx.touched(Ref.of(Ref.CAMPAIGN, dstId), nextRev);

			audit(tx, dstId, "CAMPAIGN_IMPORT",
					"Imported " + mode + " from " + Ref.of(Ref.CAMPAIGN, srcId) + " (" + source.str("title") + ")",
					Map.of("source_campaign", Ref.of(Ref.CAMPAIGN, srcId), "mode", mode), counts);

			Map<String, Object> state = campaigns.setupStateInTx(tx, tx.get("campaign", dstId));
			var result = new LinkedHashMap<String, Object>();
			result.put("campaign", Ref.of(Ref.CAMPAIGN, dstId));
			result.put("source_campaign", Ref.of(Ref.CAMPAIGN, srcId));
			result.put("mode", mode);
			result.put("imported", counts);
			result.put("player_character", newPcRef != null ? newPcRef : draft.payload().get("player_character"));
			result.put("party_characters", partyRefs);
			result.put("ref_map", remapper.publicRefMap());
			result.put("outstanding", state.get("outstanding"));
			result.put("decisions", state.get("decisions"));
			result.put("meta", state.get("meta"));
			return result;
		});
	}

	// ── REDACT (mutating: setup + post-import world/history/relationship edits) ──

	@SuppressWarnings("unchecked")
	public Map<String, Object> redact(
		String operationId, String campaignRef, Long expectedRevision, Map<String, Object> redactions, String reason) {
		long campaignId = Ref.id(campaignRef, Ref.CAMPAIGN);
		var args = new LinkedHashMap<String, Object>();
		args.put("campaign", campaignRef);
		args.put("redactions", redactions);
		args.put("reason", reason);
		return db.mutate(Database.Mutation.of("redact_campaign_material", campaignId, operationId, "PLAYER", args),
				tx -> {
					Row campaign = Harness.requireMutation(tx, campaignRef, "redact_campaign_material");
					Harness.requireRevision(campaign, "Campaign", expectedRevision);
					if (redactions == null || redactions.isEmpty()) {
						throw RpgException.invalidArgument(
								"redactions must contain at least one redaction key. Known: " + REDACTION_KEYS + ".");
					}
					for (String k : redactions.keySet()) {
						if (!REDACTION_KEYS.contains(k)) {
							throw RpgException.invalidArgument(
									"Unknown redaction key '" + k + "'. Known: " + REDACTION_KEYS + ".");
						}
					}
					boolean isSetup = "SETUP".equals(campaign.str("status"));
					var applied = new LinkedHashMap<String, Object>();

					// 1. Events (remove by ref, remove by filter, edit)
					Set<Long> removedEventIds = new LinkedHashSet<>();
					for (String eref : stringList(redactions.get("remove_events"))) {
						Row e = requireOwned(tx, campaignId, "event", eref, Ref.EVENT);
						removedEventIds.add(e.id());
					}
					if (redactions.get("remove_events_matching") instanceof Map<?, ?> filterRaw) {
						Map<String, Object> filter = (Map<String, Object>) filterRaw;
						removedEventIds.addAll(matchEventsForRemoval(tx, campaignId, filter));
					}
					if (!removedEventIds.isEmpty()) {
						for (Long eid : removedEventIds) {
							deleteEventCleanly(tx, campaignId, eid);
						}
						applied.put("events_removed", removedEventIds.size());
					}
					if (redactions.get("edit_events") instanceof List<?> edits) {
						int count = 0;
						for (Object item : edits) {
							Map<String, Object> em = requireMap(item, "edit_events[]");
							Row e = requireOwned(tx, campaignId, "event", reqStr(em, "event"), Ref.EVENT);
							var cols = new LinkedHashMap<String, Object>();
							if (em.containsKey("summary") && em.get("summary") != null) {
								cols.put("summary", em.get("summary").toString().trim());
							}
							if (em.containsKey("detail")) {
								cols.put("episodic_detail",
										em.get("detail") == null ? null : em.get("detail").toString());
							}
							if (em.containsKey("visibility") && em.get("visibility") != null) {
								cols.put("visibility", em.get("visibility").toString().toUpperCase(Locale.ROOT));
							}
							if (!cols.isEmpty()) {
								tx.update("event", e.id(), cols);
								count++;
							}
						}
						applied.put("events_edited", count);
					}

					// 2. Chronicles (clear, remove, edit)
					if (Boolean.TRUE.equals(redactions.get("clear_chronicles"))) {
						List<Row> allCh = tx.query("SELECT id FROM chronicle WHERE campaign_id = ?", campaignId);
						for (Row ch : allCh) {
							tx.delete("chronicle", ch.id());
						}
						applied.put("chronicles_removed", allCh.size());
					} else if (redactions.get("remove_chronicles") != null) {
						int count = 0;
						for (String chRef : stringList(redactions.get("remove_chronicles"))) {
							Row ch = requireOwned(tx, campaignId, "chronicle", chRef, "chronicle");
							tx.delete("chronicle", ch.id());
							count++;
						}
						applied.put("chronicles_removed", count);
					}
					if (redactions.get("edit_chronicles") instanceof List<?> chEdits) {
						int count = 0;
						for (Object item : chEdits) {
							Map<String, Object> cm = requireMap(item, "edit_chronicles[]");
							Row ch = requireOwned(tx, campaignId, "chronicle", reqStr(cm, "chronicle"), "chronicle");
							var cols = new LinkedHashMap<String, Object>();
							if (cm.containsKey("title")) {
								cols.put("title", cm.get("title") == null ? null : cm.get("title").toString().trim());
							}
							if (cm.get("summary") instanceof String s && !s.isBlank()) {
								int maxChars = "SYNOPSIS".equals(ch.str("kind")) ? ChronicleService.SYNOPSIS_MAX_CHARS
										: ChronicleService.CHAPTER_MAX_CHARS;
								if (s.trim().length() > maxChars) {
									throw RpgException.invalidArgument("Edited " + ch.str("kind") + " exceeds "
											+ maxChars + " character ceiling.");
								}
								cols.put("summary", s.trim());
							}
							if (!cols.isEmpty()) {
								tx.update("chronicle", ch.id(), cols);
								count++;
							}
						}
						applied.put("chronicles_edited", count);
					}
					if (redactions.get("add_chronicles") instanceof List<?> chAdds) {
						var addedRefs = new ArrayList<String>();
						for (Object item : chAdds) {
							Map<String, Object> cm = requireMap(item, "add_chronicles[]");
							addedRefs.add(insertSealedChronicle(tx, campaignId, cm, isSetup));
						}
						applied.put("chronicles_added", addedRefs);
					}
					if (redactions.containsKey("retire_themes") || redactions.containsKey("resolved_lore")) {
						applyLoreRetirement(tx, campaignId, redactions.get("retire_themes"),
								redactions.get("resolved_lore"), isSetup);
						if (redactions.get("retire_themes") != null) {
							applied.put("retired_themes", stringList(redactions.get("retire_themes")));
						}
						if (redactions.get("resolved_lore") != null) {
							applied.put("resolved_lore_recorded", true);
						}
					}

					// 3. Relationships (clear all, clear for character, remove pair, edit/replace)
					int relRemoved = 0;
					if (Boolean.TRUE.equals(redactions.get("clear_all_relationships"))) {
						for (Row r : tx.query("SELECT id FROM relationship WHERE campaign_id = ?", campaignId)) {
							deleteRelationshipCleanly(tx, r.id());
							relRemoved++;
						}
					}
					for (String cref : stringList(redactions.get("clear_relationships_for"))) {
						Row c = CharacterService.character(tx, campaignId, cref);
						for (Row r : tx.query(
								"SELECT id FROM relationship WHERE campaign_id = ? AND (from_character_id = ? OR to_character_id = ?)",
								campaignId, c.id(), c.id())) {
							deleteRelationshipCleanly(tx, r.id());
							relRemoved++;
						}
					}
					if (redactions.get("remove_relationships") instanceof List<?> remRels) {
						for (Object item : remRels) {
							Map<String, Object> rm = requireMap(item, "remove_relationships[]");
							String aRef = str(rm, "a") != null ? str(rm, "a") : reqStr(rm, "from");
							String bRef = str(rm, "b") != null ? str(rm, "b") : reqStr(rm, "to");
							boolean mutual = !Boolean.FALSE.equals(rm.get("mutual"));
							Row a = CharacterService.character(tx, campaignId, aRef);
							Row b = CharacterService.character(tx, campaignId, bRef);
							String sql = mutual
									? "SELECT id FROM relationship WHERE campaign_id = ? AND ((from_character_id = ? AND to_character_id = ?) OR (from_character_id = ? AND to_character_id = ?))"
									: "SELECT id FROM relationship WHERE campaign_id = ? AND from_character_id = ? AND to_character_id = ?";
							List<Row> hits = mutual ? tx.query(sql, campaignId, a.id(), b.id(), b.id(), a.id())
									: tx.query(sql, campaignId, a.id(), b.id());
							for (Row r : hits) {
								deleteRelationshipCleanly(tx, r.id());
								relRemoved++;
							}
						}
					}
					if (relRemoved > 0) {
						applied.put("relationships_removed", relRemoved);
					}
					if (redactions.get("edit_relationships") instanceof List<?> editRels) {
						int count = 0;
						for (Object item : editRels) {
							Map<String, Object> em = requireMap(item, "edit_relationships[]");
							Row from = CharacterService.character(tx, campaignId, reqStr(em, "from"));
							Row to = CharacterService.character(tx, campaignId, reqStr(em, "to"));
							boolean mutual = Boolean.TRUE.equals(em.get("mutual"));
							upsertRedactedRelationship(tx, campaignId, from.id(), to.id(), em);
							count++;
							if (mutual) {
								upsertRedactedRelationship(tx, campaignId, to.id(), from.id(), em);
								count++;
							}
						}
						applied.put("relationships_edited", count);
					}

					// 4. Characters & character sheets
					if (redactions.get("remove_characters") != null) {
						int count = 0;
						for (String cref : stringList(redactions.get("remove_characters"))) {
							Row c = CharacterService.character(tx, campaignId, cref);
							if (!isSetup && tx.count(
									"SELECT COUNT(*) FROM player_control_assignment WHERE campaign_id = ? AND character_id = ? AND active = 1",
									campaignId, c.id()) > 0) {
								throw RpgException.notAllowed("Cannot remove the active player_character (" + cref
										+ ") during play; transfer control first.");
							}
							archiveCharacterCleanly(tx, campaignId, c, isSetup);
							count++;
						}
						applied.put("characters_removed", count);
					}
					if (redactions.get("edit_characters") instanceof List<?> charEdits) {
						int count = 0;
						for (Object item : charEdits) {
							Map<String, Object> ce = requireMap(item, "edit_characters[]");
							Row c = CharacterService.character(tx, campaignId, reqStr(ce, "character"));
							redactCharacter(tx, campaignId, c, ce, isSetup);
							count++;
						}
						applied.put("characters_edited", count);
					}

					// 5. Factions, quests, world events, locations
					if (redactions.get("remove_factions") != null) {
						int count = 0;
						for (String fref : stringList(redactions.get("remove_factions"))) {
							Row f = requireOwned(tx, campaignId, "faction", fref, "faction");
							for (Row acc : tx.query(
									"SELECT id FROM account WHERE campaign_id = ? AND owner_kind = 'FACTION' AND owner_id = ?",
									campaignId, f.id())) {
								tx.update("account", acc.id(), cols("owner_kind", "OTHER", "owner_id", null));
							}
							tx.delete("faction", f.id());
							count++;
						}
						applied.put("factions_removed", count);
					}
					if (redactions.get("edit_factions") instanceof List<?> facEdits) {
						int count = 0;
						for (Object item : facEdits) {
							Map<String, Object> fm = requireMap(item, "edit_factions[]");
							String fref = reqStr(fm, "faction");
							var body = new LinkedHashMap<>(fm);
							body.remove("faction");
							NarrativeService.applyOne(tx, campaignId, "FACTION_STATE", fref, body, "GM");
							count++;
						}
						applied.put("factions_edited", count);
					}
					if (redactions.get("remove_quests") != null) {
						int count = 0;
						for (String qref : stringList(redactions.get("remove_quests"))) {
							Row q = requireOwned(tx, campaignId, "quest", qref, "quest");
							tx.delete("quest", q.id());
							count++;
						}
						applied.put("quests_removed", count);
					}
					if (redactions.get("edit_quests") instanceof List<?> questEdits) {
						int count = 0;
						for (Object item : questEdits) {
							Map<String, Object> qm = requireMap(item, "edit_quests[]");
							Row q = requireOwned(tx, campaignId, "quest", reqStr(qm, "quest"), "quest");
							var cols = new LinkedHashMap<String, Object>();
							if (qm.get("title") instanceof String qt && !qt.isBlank()) {
								cols.put("title", qt.trim());
							}
							if (qm.get("status") instanceof String qs && !qs.isBlank()) {
								String st = qs.trim().toUpperCase(Locale.ROOT);
								if (!Set.of("OFFERED", "ACCEPTED", "COMPLETED", "FAILED", "ABANDONED").contains(st)) {
									throw RpgException.invalidArgument("Invalid quest status '" + qs + "'.");
								}
								cols.put("status", st);
							}
							Map<String, Object> qp = q.isNull("payload_json") ? new LinkedHashMap<>()
									: new LinkedHashMap<>(q.map("payload_json"));
							for (String pk : List.of("summary", "resolution", "notes")) {
								if (qm.containsKey(pk)) {
									if (qm.get(pk) == null) {
										qp.remove(pk);
									} else {
										qp.put(pk, qm.get(pk));
									}
								}
							}
							cols.put("payload_json", Json.write(qp));
							cols.put("revision", q.lng("revision") + 1);
							tx.update("quest", q.id(), cols);
							count++;
						}
						applied.put("quests_edited", count);
					}
					if (redactions.get("remove_world_events") != null) {
						int count = 0;
						for (String wref : stringList(redactions.get("remove_world_events"))) {
							Row w = requireOwned(tx, campaignId, "world_event", wref, "world_event");
							tx.delete("world_event", w.id());
							count++;
						}
						applied.put("world_events_removed", count);
					}
					if (redactions.get("edit_world_events") instanceof List<?> weEdits) {
						int count = 0;
						for (Object item : weEdits) {
							Map<String, Object> wm = requireMap(item, "edit_world_events[]");
							Row w = requireOwned(tx, campaignId, "world_event", reqStr(wm, "world_event"),
									"world_event");
							var cols = new LinkedHashMap<String, Object>();
							if (wm.get("title") instanceof String wt && !wt.isBlank()) {
								cols.put("title", wt.trim());
							}
							if (Boolean.TRUE.equals(wm.get("clear_channels"))) {
								cols.put("channels_json", Json.write(List.of()));
							}
							Map<String, Object> wp = w.isNull("payload_json") ? new LinkedHashMap<>()
									: new LinkedHashMap<>(w.map("payload_json"));
							if (wm.get("status") instanceof String ws && !ws.isBlank()) {
								wp.put("status", ws.trim().toUpperCase(Locale.ROOT));
								if ("RESOLVED".equalsIgnoreCase(ws.trim()) && !wm.containsKey("clear_channels")) {
									cols.put("channels_json", Json.write(List.of()));
								}
							}
							if (wm.containsKey("summary")) {
								if (wm.get("summary") == null) {
									wp.remove("summary");
								} else {
									wp.put("summary", wm.get("summary"));
								}
							}
							cols.put("payload_json", Json.write(wp));
							cols.put("revision", w.lng("revision") + 1);
							tx.update("world_event", w.id(), cols);
							count++;
						}
						applied.put("world_events_edited", count);
					}
					if (redactions.get("remove_locations") != null) {
						int count = 0;
						for (String lref : stringList(redactions.get("remove_locations"))) {
							Row l = requireOwned(tx, campaignId, "location", lref, Ref.LOCATION);
							if (!isSetup && Objects.equals(campaign.lng("current_location_id"), l.id())) {
								throw RpgException
										.notAllowed("Cannot remove the party's current location (" + lref + ").");
							}
							deleteLocationCleanly(tx, campaignId, l.id());
							count++;
						}
						applied.put("locations_removed", count);
					}
					if (redactions.get("edit_locations") instanceof List<?> locEdits) {
						int count = 0;
						for (Object item : locEdits) {
							Map<String, Object> lm = requireMap(item, "edit_locations[]");
							Row l = requireOwned(tx, campaignId, "location", reqStr(lm, "location"), Ref.LOCATION);
							var cols = new LinkedHashMap<String, Object>();
							if (lm.get("name") instanceof String n && !n.isBlank()) {
								cols.put("name", n.trim());
							}
							if (lm.containsKey("description")) {
								cols.put("description",
										lm.get("description") == null ? null : lm.get("description").toString());
							}
							if (lm.containsKey("tags")) {
								cols.put("tags_json", lm.get("tags") == null ? null : Json.write(lm.get("tags")));
							}
							if (!cols.isEmpty()) {
								cols.put("revision", l.lng("revision") + 1);
								tx.update("location", l.id(), cols);
								count++;
							}
						}
						applied.put("locations_edited", count);
					}

					var result = new LinkedHashMap<String, Object>();
					result.put("campaign", Ref.of(Ref.CAMPAIGN, campaignId));
					result.put("applied", applied);
					if (isSetup) {
						Row draftRow = CampaignService.draftRow(tx, campaignId);
						SetupDraft draft = new SetupDraft(draftRow.map("payload_json"));
						if (draft.section("import") != null) {
							draft.section("import").put("redactions_reviewed", true);
							tx.update("campaign_setup_draft", draftRow.id(), Map.of("payload_json",
									Json.write(draft.payload()), "revision", draftRow.lng("revision") + 1));
						}
						Row cur = tx.get("campaign", campaignId);
						long nextRev = cur.lng("revision") + 1;
						tx.update("campaign", campaignId,
								Map.of("harness_state", draft.deriveState(tx, campaignId).name(), "revision", nextRev));
						tx.touched(Ref.of(Ref.CAMPAIGN, campaignId), nextRev);
						Map<String, Object> state = campaigns.setupStateInTx(tx, tx.get("campaign", campaignId));
						result.put("outstanding", state.get("outstanding"));
						result.put("decisions", state.get("decisions"));
						result.put("meta", state.get("meta"));
					} else {
						Row cur = tx.get("campaign", campaignId);
						long nextRev = cur.lng("revision") + 1;
						tx.update("campaign", campaignId, Map.of("revision", nextRev));
						tx.touched(Ref.of(Ref.CAMPAIGN, campaignId), nextRev);
						result.put("meta", Harness.meta(tx.get("campaign", campaignId), null));
					}

					audit(tx, campaignId, "CAMPAIGN_REDACT",
							reason == null || reason.isBlank() ? "Campaign material redacted" : reason.trim(),
							redactions, applied);
					return result;
				});
	}

	/**
	 * Enforces non-PEGI-18 policy across any characters and relationships already imported into a
	 * setup campaign when {@code content_profile} is subsequently set below {@code PEGI_18}.
	 */
	static void stripIntimateMaterialInCampaign(Tx tx, long campaignId) {
		for (Row wi : tx.query("SELECT id FROM want_identity WHERE campaign_id = ? AND kind = 'intimate'",
				campaignId)) {
			tx.delete("want_identity", wi.id());
		}
		for (Row c : tx.query("SELECT id, intimacy_json, revision FROM character WHERE campaign_id = ?", campaignId)) {
			if (!c.isNull("intimacy_json")) {
				tx.update("character", c.id(), cols("intimacy_json", null, "revision", c.lng("revision") + 1));
			}
		}
		for (Row r : tx.query("SELECT id, profile_json, revision FROM relationship WHERE campaign_id = ?",
				campaignId)) {
			if (!r.isNull("profile_json")) {
				Map<String, Object> cleaned = stripIntimateRelationshipKeys(r.map("profile_json"));
				tx.update("relationship", r.id(), cols("profile_json", cleaned.isEmpty() ? null : Json.write(cleaned),
						"revision", r.lng("revision") + 1));
			}
		}
	}

	// =========================================================================
	// Copy Helpers (Transactional Deep Copy + Reference Remapping)
	// =========================================================================

	private static Row requireSourceCampaign(Tx tx, Row target, String sourceCampaignRef) {
		Row source = Harness.campaign(tx, sourceCampaignRef);
		if (source.id() == target.id()) {
			throw RpgException.invalidArgument(
					"source_campaign must be a different campaign from " + Ref.of(Ref.CAMPAIGN, target.id()) + ".");
		}
		if ("SETUP".equals(source.str("status"))) {
			throw RpgException
					.invalidArgument(sourceCampaignRef + " is still in SETUP and cannot be used as an import source.");
		}
		return source;
	}

	private static Set<Long> collectCharacterCustomContent(Tx tx, Set<Long> charIds, boolean includeInventory) {
		Set<Long> out = new LinkedHashSet<>();
		for (Long cid : charIds) {
			Row c = tx.get("character", cid);
			if (!c.isNull("background_ref") && c.str("background_ref").startsWith("content:")) {
				out.add(Ref.id(c.str("background_ref"), Ref.CONTENT));
			}
			if (includeInventory) {
				for (Row inv : tx.query(
						"WITH RECURSIVE owned(id) AS (SELECT id FROM inventory_entry WHERE character_id = ? "
								+ "UNION ALL SELECT e.id FROM inventory_entry e JOIN owned o ON e.container_entry_id = o.id) "
								+ "SELECT e.custom_content_id FROM inventory_entry e JOIN owned o ON e.id = o.id WHERE e.custom_content_id IS NOT NULL",
						cid)) {
					out.add(inv.lng("custom_content_id"));
				}
			}
		}
		return out;
	}

	private static int copyCustomContent(Tx tx, long srcId, long dstId, Set<Long> onlyIds, RefRemapper remapper) {
		int count = 0;
		for (Row row : tx.query("SELECT * FROM custom_content WHERE campaign_id = ? ORDER BY id", srcId)) {
			if (onlyIds != null && !onlyIds.contains(row.id())) {
				continue;
			}
			// Reuse matching symbolic_id if already imported into dstId
			if (!row.isNull("symbolic_id")) {
				Optional<Row> existing = tx.queryOne(
						"SELECT id FROM custom_content WHERE campaign_id = ? AND symbolic_id = ?", dstId,
						row.str("symbolic_id"));
				if (existing.isPresent()) {
					remapper.put("content", row.id(), existing.get().id());
					continue;
				}
			}
			var cols = copyColumns(row, "id", "campaign_id", "revision", "created_at");
			cols.put("campaign_id", dstId);
			cols.put("revision", 0L);
			cols.put("created_at", Instant.now().toString());
			long newId = tx.insert("custom_content", cols);
			remapper.put("content", row.id(), newId);
			count++;
		}
		return count;
	}

	private static int copyLocationsAndConnections(Tx tx, long srcId, long dstId, RefRemapper remapper) {
		List<Row> locations = tx.query("SELECT * FROM location WHERE campaign_id = ? ORDER BY id", srcId);
		// Pass 1: insert locations with parent_id = null, then link parent_id in Pass 2 so arbitrary parent order works
		for (Row loc : locations) {
			var cols = copyColumns(loc, "id", "campaign_id", "parent_id", "revision");
			cols.put("campaign_id", dstId);
			cols.put("parent_id", null);
			cols.put("revision", 0L);
			long newId = tx.insert("location", cols);
			remapper.put("location", loc.id(), newId);
		}
		for (Row loc : locations) {
			if (!loc.isNull("parent_id")) {
				Long newParent = remapper.mapId("location", loc.lng("parent_id"));
				if (newParent != null) {
					tx.update("location", remapper.mapId("location", loc.id()), Map.of("parent_id", newParent));
				}
			}
		}
		for (Row conn : tx.query("SELECT * FROM location_connection WHERE campaign_id = ? ORDER BY id", srcId)) {
			Long a = remapper.mapId("location", conn.lng("location_a_id"));
			Long b = remapper.mapId("location", conn.lng("location_b_id"));
			if (a == null || b == null || Objects.equals(a, b)) {
				continue;
			}
			var cols = copyColumns(conn, "id", "campaign_id", "location_a_id", "location_b_id");
			cols.put("campaign_id", dstId);
			cols.put("location_a_id", Math.min(a, b));
			cols.put("location_b_id", Math.max(a, b));
			long newConnId = tx.insert("location_connection", cols);
			remapper.put("connection", conn.id(), newConnId);
		}
		return locations.size();
	}

	private int copyMapAssets(Tx tx, long srcId, long dstId, RefRemapper remapper) {
		int count = 0;
		for (Row a : tx.query("SELECT * FROM map_asset WHERE campaign_id = ? ORDER BY id", srcId)) {
			String hash = a.str("content_hash");
			double repeatFt = ((Number) a.get("repeat_ft")).doubleValue();
			if (assets != null) {
				Path srcPath = assets.assetPath(srcId, hash);
				if (Files.isRegularFile(srcPath)) {
					try {
						assets.importPng(dstId, Files.readAllBytes(srcPath), repeatFt);
					} catch (IOException e) {
						throw RpgException.internal("Failed copying map asset " + hash, e);
					}
				}
			}
			var cols = copyColumns(a, "id", "campaign_id", "revision");
			cols.put("campaign_id", dstId);
			cols.put("revision", 0L);
			long newId = tx.insert("map_asset", cols);
			remapper.put("asset", a.id(), newId);
			count++;
		}
		return count;
	}

	private static int copyAtlasesPreparationsAndScenes(Tx tx, long srcId, long dstId, RefRemapper remapper) {
		for (Row at : tx.query("SELECT * FROM map_atlas WHERE campaign_id = ? ORDER BY id", srcId)) {
			var cols = copyColumns(at, "id", "campaign_id", "revision");
			cols.put("campaign_id", dstId);
			cols.put("revision", 0L);
			long newId = tx.insert("map_atlas", cols);
			remapper.put("atlas", at.id(), newId);
		}
		List<Row> preps = tx.query("SELECT * FROM map_preparation WHERE campaign_id = ? ORDER BY id", srcId);
		for (Row p : preps) {
			var cols = copyColumns(p, "id", "campaign_id", "location_id", "payload_json", "commitments_json",
					"source_revisions_json", "reference_map_json", "published_map_id", "revision");
			cols.put("campaign_id", dstId);
			cols.put("location_id", remapper.mapNullable("location", p.lng("location_id")));
			cols.put("payload_json", remapper.remapJsonColumn(p.str("payload_json")));
			cols.put("commitments_json", remapper.remapJsonColumn(p.str("commitments_json")));
			cols.put("source_revisions_json", remapper.remapJsonColumn(p.str("source_revisions_json")));
			cols.put("reference_map_json", remapper.remapJsonColumn(p.str("reference_map_json")));
			cols.put("published_map_id", null);
			cols.put("revision", 0L);
			long newId = tx.insert("map_preparation", cols);
			remapper.put("preparation", p.id(), newId);
		}
		List<Row> scenes = tx.query("SELECT * FROM map_scene WHERE campaign_id = ? ORDER BY id", srcId);
		for (Row s : scenes) {
			var cols = copyColumns(s, "id", "campaign_id", "location_id", "preparation_id", "atlas_id", "document_json",
					"revision");
			cols.put("campaign_id", dstId);
			cols.put("location_id", remapper.mapNullable("location", s.lng("location_id")));
			cols.put("preparation_id", remapper.mapNullable("preparation", s.lng("preparation_id")));
			cols.put("atlas_id", remapper.mapNullable("atlas", s.lng("atlas_id")));
			cols.put("document_json", remapper.remapJsonColumn(s.str("document_json")));
			cols.put("revision", 0L);
			long newId = tx.insert("map_scene", cols);
			remapper.put("map", s.id(), newId);
		}
		// Back-link map_preparation.published_map_id
		for (Row p : preps) {
			if (!p.isNull("published_map_id")) {
				Long newMapId = remapper.mapId("map", p.lng("published_map_id"));
				Long newPrepId = remapper.mapId("preparation", p.id());
				if (newMapId != null && newPrepId != null) {
					tx.update("map_preparation", newPrepId, Map.of("published_map_id", newMapId));
				}
			}
		}
		for (Row obj : tx.query("SELECT * FROM map_object WHERE campaign_id = ? ORDER BY id", srcId)) {
			var cols = copyColumns(obj, "id", "campaign_id", "preparation_id", "scene_id", "entity_ref", "room_id",
					"placement_json", "properties_json", "revision");
			cols.put("campaign_id", dstId);
			cols.put("preparation_id", remapper.mapNullable("preparation", obj.lng("preparation_id")));
			cols.put("scene_id", remapper.mapNullable("map", obj.lng("scene_id")));
			cols.put("entity_ref",
					obj.isNull("entity_ref") ? null : remapper.remapString(obj.str("entity_ref"), false));
			cols.put("room_id", remapper.mapNullable("location", obj.lng("room_id")));
			cols.put("placement_json", remapper.remapJsonColumn(obj.str("placement_json")));
			cols.put("properties_json", remapper.remapJsonColumn(obj.str("properties_json")));
			cols.put("revision", 0L);
			tx.insert("map_object", cols);
		}
		for (Row feat : tx.query("SELECT * FROM map_feature WHERE campaign_id = ? ORDER BY id", srcId)) {
			Long newAtlas = remapper.mapId("atlas", feat.lng("atlas_id"));
			Long newMap = remapper.mapId("map", feat.lng("map_id"));
			if (newAtlas == null || newMap == null) {
				continue;
			}
			var cols = copyColumns(feat, "id", "campaign_id", "atlas_id", "map_id", "properties_json", "graph_ref",
					"revision");
			cols.put("campaign_id", dstId);
			cols.put("atlas_id", newAtlas);
			cols.put("map_id", newMap);
			cols.put("properties_json", remapper.remapJsonColumn(feat.str("properties_json")));
			cols.put("graph_ref", feat.isNull("graph_ref") ? null : remapper.remapString(feat.str("graph_ref"), false));
			cols.put("revision", 0L);
			tx.insert("map_feature", cols);
		}
		for (Row tr : tx.query("SELECT * FROM travel_risk WHERE campaign_id = ? ORDER BY id", srcId)) {
			var cols = copyColumns(tr, "id", "campaign_id", "scope_ref", "policy_json", "revision");
			cols.put("campaign_id", dstId);
			cols.put("scope_ref", remapper.remapString(tr.str("scope_ref"), false));
			cols.put("policy_json", remapper.remapJsonColumn(tr.str("policy_json")));
			cols.put("revision", 0L);
			tx.insert("travel_risk", cols);
		}
		return scenes.size();
	}

	private int copyCharacters(
		Tx tx, long srcId, long dstId, Set<Long> onlyIds, Long selectedPcSrcId, Set<Long> selectedPartySrcIds,
		boolean worldMode, boolean includeInventory, boolean pegi18Allowed, RefRemapper remapper) {
		int count = 0;
		for (Row c : tx.query(
				"SELECT * FROM character WHERE campaign_id = ? AND lifecycle IN ('ACTIVE','FINALIZED_DRAFT') ORDER BY id",
				srcId)) {
			if (onlyIds != null && !onlyIds.contains(c.id())) {
				continue;
			}
			boolean isStartingRoster = Objects.equals(c.id(), selectedPcSrcId) || selectedPartySrcIds.contains(c.id());
			String lifecycle = (!worldMode || isStartingRoster) ? "FINALIZED_DRAFT" : "ACTIVE";
			String lifeState = "DYING".equals(c.str("life_state")) ? "ALIVE" : c.str("life_state");

			var cols = copyColumns(c, "id", "campaign_id", "lifecycle", "life_state", "background_ref",
					"origin_seed_id", "creation_json", "current_hp", "temp_hp", "exhaustion", "money_cp", "location_id",
					"encounter_id", "death_saves_json", "last_long_rest_seq", "intimacy_json", "revision",
					"created_at");
			cols.put("campaign_id", dstId);
			cols.put("lifecycle", lifecycle);
			cols.put("life_state", lifeState);
			if (!c.isNull("background_ref")) {
				cols.put("background_ref", remapper.remapString(c.str("background_ref"), false));
			}
			cols.put("origin_seed_id", null);
			Map<String, Object> creation = c.isNull("creation_json") ? new LinkedHashMap<>()
					: new LinkedHashMap<>(c.map("creation_json"));
			creation.put("imported", true);
			creation.put("imported_from",
					Map.of("campaign", Ref.of(Ref.CAMPAIGN, srcId), "character", Ref.of(Ref.CHARACTER, c.id())));
			if (!includeInventory) {
				creation.put("grant_starting_equipment", true);
			}
			cols.put("creation_json", Json.write(creation));
			Integer maxHp = c.integer("max_hp");
			cols.put("current_hp", "DEAD".equals(lifeState) ? 0 : maxHp);
			cols.put("temp_hp", 0L);
			cols.put("exhaustion", 0L);
			cols.put("money_cp", includeInventory ? c.lng("money_cp") : 0L);
			cols.put("location_id", worldMode ? remapper.mapNullable("location", c.lng("location_id")) : null);
			cols.put("encounter_id", null);
			cols.put("death_saves_json", null);
			cols.put("last_long_rest_seq", null);
			cols.put("intimacy_json", pegi18Allowed ? c.str("intimacy_json") : null);
			cols.put("revision", 0L);
			cols.put("created_at", Instant.now().toString());
			long newCharId = tx.insert("character", cols);
			remapper.put("character", c.id(), newCharId);

			for (Row cc : tx.query("SELECT * FROM character_class WHERE character_id = ? ORDER BY id", c.id())) {
				var cCols = copyColumns(cc, "id", "character_id");
				cCols.put("character_id", newCharId);
				tx.insert("character_class", cCols);
			}
			for (Row ct : tx.query("SELECT * FROM character_trait WHERE character_id = ? ORDER BY id", c.id())) {
				var tCols = copyColumns(ct, "id", "character_id", "content_ref", "payload_json");
				tCols.put("character_id", newCharId);
				tCols.put("content_ref", remapper.remapString(ct.str("content_ref"), false));
				tCols.put("payload_json",
						ct.isNull("payload_json") ? null : remapper.remapJsonColumn(ct.str("payload_json")));
				tx.insert("character_trait", tCols);
			}
			for (Row rs : tx.query("SELECT * FROM resource_state WHERE character_id = ? ORDER BY id", c.id())) {
				var rCols = copyColumns(rs, "id", "character_id", "current");
				rCols.put("character_id", newCharId);
				// Start the new campaign rested at resource maxima unless DEAD
				rCols.put("current", "DEAD".equals(lifeState) ? rs.lng("current") : rs.lng("max"));
				tx.insert("resource_state", rCols);
			}
			if (includeInventory) {
				copyInventoryTreeForCharacter(tx, dstId, c.id(), newCharId, remapper);
			}
			for (Row wi : tx.query("SELECT * FROM want_identity WHERE character_id = ? ORDER BY id", c.id())) {
				if (!pegi18Allowed && "intimate".equals(wi.str("kind"))) {
					continue;
				}
				var wCols = new LinkedHashMap<String, Object>();
				wCols.put("campaign_id", dstId);
				wCols.put("character_id", newCharId);
				wCols.put("kind", wi.str("kind"));
				wCols.put("legacy_note", wi.str("legacy_note"));
				long newWantId = tx.rawInsert("want_identity", wCols);
				remapper.put("want", wi.id(), newWantId);
			}
			count++;
		}
		return count;
	}

	private static void copyInventoryTreeForCharacter(
		Tx tx, long dstId, long srcCharId, long dstCharId, RefRemapper remapper) {
		List<Row> items = tx.query("WITH RECURSIVE owned(id, depth) AS ("
				+ "SELECT id, 0 FROM inventory_entry WHERE character_id = ? "
				+ "UNION ALL SELECT e.id, o.depth + 1 FROM inventory_entry e JOIN owned o ON e.container_entry_id = o.id"
				+ ") SELECT e.* FROM inventory_entry e JOIN owned o ON e.id = o.id ORDER BY o.depth, e.id", srcCharId);
		for (Row item : items) {
			var cols = copyColumns(item, "id", "campaign_id", "character_id", "location_id", "container_entry_id",
					"custom_content_id");
			cols.put("campaign_id", dstId);
			if (!item.isNull("container_entry_id")) {
				Long newParent = remapper.mapId("inventory", item.lng("container_entry_id"));
				if (newParent == null) {
					continue;
				}
				cols.put("character_id", null);
				cols.put("location_id", null);
				cols.put("container_entry_id", newParent);
			} else {
				cols.put("character_id", dstCharId);
				cols.put("location_id", null);
				cols.put("container_entry_id", null);
			}
			cols.put("custom_content_id", remapper.mapNullable("content", item.lng("custom_content_id")));
			long newEntryId = tx.insert("inventory_entry", cols);
			remapper.put("inventory", item.id(), newEntryId);
		}
	}

	private static void copyLocationInventory(Tx tx, long srcId, long dstId, RefRemapper remapper) {
		List<Row> items = tx.query("WITH RECURSIVE owned(id, depth) AS ("
				+ "SELECT id, 0 FROM inventory_entry WHERE campaign_id = ? AND location_id IS NOT NULL "
				+ "UNION ALL SELECT e.id, o.depth + 1 FROM inventory_entry e JOIN owned o ON e.container_entry_id = o.id"
				+ ") SELECT e.* FROM inventory_entry e JOIN owned o ON e.id = o.id ORDER BY o.depth, e.id", srcId);
		for (Row item : items) {
			var cols = copyColumns(item, "id", "campaign_id", "character_id", "location_id", "container_entry_id",
					"custom_content_id");
			cols.put("campaign_id", dstId);
			if (!item.isNull("container_entry_id")) {
				Long newParent = remapper.mapId("inventory", item.lng("container_entry_id"));
				if (newParent == null) {
					continue;
				}
				cols.put("character_id", null);
				cols.put("location_id", null);
				cols.put("container_entry_id", newParent);
			} else {
				Long newLoc = remapper.mapId("location", item.lng("location_id"));
				if (newLoc == null) {
					continue;
				}
				cols.put("character_id", null);
				cols.put("location_id", newLoc);
				cols.put("container_entry_id", null);
			}
			cols.put("custom_content_id", remapper.mapNullable("content", item.lng("custom_content_id")));
			long newEntryId = tx.insert("inventory_entry", cols);
			remapper.put("inventory", item.id(), newEntryId);
		}
	}

	@SuppressWarnings("unchecked")
	private static void finalizeCharacterBiographies(Tx tx, long srcId, RefRemapper remapper, boolean pegi18Allowed) {
		for (var entry : remapper.mapOf("character").entrySet()) {
			long srcCharId = entry.getKey();
			long dstCharId = entry.getValue();
			Row srcChar = tx.get("character", srcCharId);
			var updates = new LinkedHashMap<String, Object>();
			if (!srcChar.isNull("biography_json")) {
				Map<String, Object> bio = remapProfileAggregate(srcChar.map("biography_json"), remapper);
				updates.put("biography_json", bio.isEmpty() ? null : Json.write(bio));
			}
			if (pegi18Allowed && !srcChar.isNull("intimacy_json")) {
				Map<String, Object> intim = remapProfileAggregate(srcChar.map("intimacy_json"), remapper);
				updates.put("intimacy_json", intim.isEmpty() ? null : Json.write(intim));
			}
			if (!srcChar.isNull("agenda_json")) {
				updates.put("agenda_json", remapper.remapJsonColumn(srcChar.str("agenda_json")));
			}
			if (!updates.isEmpty()) {
				tx.update("character", dstCharId, updates);
			}
		}
	}

	@SuppressWarnings("unchecked")
	private static Map<String, Object> remapProfileAggregate(Map<String, Object> raw, RefRemapper remapper) {
		Map<String, Object> mapped = (Map<String, Object>) remapper.remapValue(raw, true);
		if (mapped.get("wants") instanceof List<?> wantsList) {
			var cleanedWants = new ArrayList<Object>(wantsList.size());
			for (Object wObj : wantsList) {
				if (wObj instanceof Map<?, ?> wm) {
					var wCopy = new LinkedHashMap<String, Object>((Map<String, Object>) wm);
					// Strip resolved_by if that event was not imported into the target campaign
					if (wCopy.get("resolved_by") instanceof String rb && rb.startsWith("event:")) {
						long evId = Ref.id(rb, Ref.EVENT);
						if (!remapper.hasTarget("event", evId)) {
							wCopy.remove("resolved_by");
						}
					}
					if (wCopy.get("_engine") instanceof Map<?, ?> eng) {
						var engCopy = new LinkedHashMap<String, Object>((Map<String, Object>) eng);
						if (engCopy.containsKey("closed_journal_id")) {
							engCopy.put("closed_journal_id", 0L);
						}
						wCopy.put("_engine", engCopy);
					}
					if (wCopy.containsKey("_closed_journal_id")) {
						wCopy.put("_closed_journal_id", 0L);
					}
					cleanedWants.add(wCopy);
				} else {
					cleanedWants.add(wObj);
				}
			}
			mapped.put("wants", cleanedWants);
		}
		return mapped;
	}

	private static int copyEvents(Tx tx, long srcId, long dstId, Set<Long> participantFilter, RefRemapper remapper) {
		List<Row> events;
		if (participantFilter == null) {
			events = tx.query("SELECT * FROM event WHERE campaign_id = ? ORDER BY id", srcId);
		} else {
			String placeholders = String.join(",", Collections.nCopies(participantFilter.size(), "?"));
			var qArgs = new ArrayList<Object>();
			qArgs.add(srcId);
			qArgs.addAll(participantFilter);
			events = tx.query(
					"SELECT DISTINCT e.* FROM event e JOIN event_actor ea ON ea.event_id = e.id "
							+ "WHERE e.campaign_id = ? AND ea.character_id IN (" + placeholders + ") ORDER BY e.id",
					qArgs.toArray());
		}
		for (Row e : events) {
			var cols = copyColumns(e, "id", "campaign_id", "payload_json", "visibility_targets_json", "location_id",
					"session_id");
			cols.put("campaign_id", dstId);
			cols.put("payload_json", e.isNull("payload_json") ? null : remapper.remapJsonColumn(e.str("payload_json")));
			cols.put("visibility_targets_json", e.isNull("visibility_targets_json") ? null
					: remapper.remapJsonColumn(e.str("visibility_targets_json")));
			cols.put("location_id", remapper.mapNullable("location", e.lng("location_id")));
			cols.put("session_id", null);
			long newEventId = tx.insert("event", cols);
			remapper.put("event", e.id(), newEventId);

			for (Row ea : tx.query("SELECT character_id FROM event_actor WHERE event_id = ? ORDER BY id", e.id())) {
				Long newActor = remapper.mapId("character", ea.lng("character_id"));
				if (newActor != null) {
					tx.insert("event_actor", Map.of("event_id", newEventId, "character_id", newActor));
				}
			}
		}
		for (Row e : events) {
			Long newEventId = remapper.mapId("event", e.id());
			for (Row ec : tx.query("SELECT caused_by_event_id FROM event_causal WHERE event_id = ? ORDER BY id",
					e.id())) {
				Long newCause = remapper.mapId("event", ec.lng("caused_by_event_id"));
				if (newEventId != null && newCause != null) {
					tx.insert("event_causal", Map.of("event_id", newEventId, "caused_by_event_id", newCause));
				}
			}
		}
		return events.size();
	}

	private static int copyChronicles(Tx tx, long srcId, long dstId, RefRemapper remapper) {
		int count = 0;
		for (Row ch : tx.query("SELECT * FROM chronicle WHERE campaign_id = ? ORDER BY id", srcId)) {
			var cols = copyColumns(ch, "id", "campaign_id", "covers_json");
			cols.put("campaign_id", dstId);
			if (!ch.isNull("covers_json")) {
				List<Long> mappedCovers = new ArrayList<>();
				for (Object o : ch.list("covers_json")) {
					if (o instanceof Number n) {
						Long mc = remapper.mapId("chronicle", n.longValue());
						if (mc != null) {
							mappedCovers.add(mc);
						}
					}
				}
				cols.put("covers_json", Json.write(mappedCovers));
			} else {
				cols.put("covers_json", null);
			}
			long newChId = tx.insert("chronicle", cols);
			remapper.put("chronicle", ch.id(), newChId);
			count++;
		}
		return count;
	}

	private static void copyPartyMembershipHistory(
		Tx tx, long srcId, long dstId, long srcClockSeq, RefRemapper remapper) {
		for (Row pm : tx.query("SELECT * FROM party_membership WHERE campaign_id = ? ORDER BY id", srcId)) {
			Long newCharId = remapper.mapId("character", pm.lng("character_id"));
			if (newCharId == null) {
				continue;
			}
			var cols = copyColumns(pm, "id", "campaign_id", "character_id", "state", "left_time", "left_seq",
					"cause_event_id", "notes");
			cols.put("campaign_id", dstId);
			cols.put("character_id", newCharId);
			String state = pm.str("state");
			if (Set.of("ACTIVE", "SEPARATED", "GUEST").contains(state)) {
				// Close the prior campaign's open party episode so the new campaign starts its own party cleanly
				cols.put("state", "ENDED");
				cols.put("left_time", GameTime.render(srcClockSeq));
				cols.put("left_seq", srcClockSeq);
				cols.put("notes", pm.isNull("notes") ? "previous campaign" : pm.str("notes") + " (previous campaign)");
			} else {
				cols.put("state", state);
				cols.put("left_time", pm.str("left_time"));
				cols.put("left_seq", pm.lng("left_seq"));
				cols.put("notes", pm.str("notes"));
			}
			cols.put("cause_event_id", remapper.mapNullable("event", pm.lng("cause_event_id")));
			tx.insert("party_membership", cols);
		}
	}

	private static int copyRelationships(
		Tx tx, long srcId, long dstId, Set<Long> onlyCharIds, boolean pegi18Allowed, RefRemapper remapper) {
		int count = 0;
		for (Row r : tx.query("SELECT * FROM relationship WHERE campaign_id = ? ORDER BY id", srcId)) {
			if (onlyCharIds != null && (!onlyCharIds.contains(r.lng("from_character_id"))
					|| !onlyCharIds.contains(r.lng("to_character_id")))) {
				continue;
			}
			Long newFrom = remapper.mapId("character", r.lng("from_character_id"));
			Long newTo = remapper.mapId("character", r.lng("to_character_id"));
			if (newFrom == null || newTo == null) {
				continue;
			}
			var cols = copyColumns(r, "id", "campaign_id", "from_character_id", "to_character_id", "profile_json",
					"revision");
			cols.put("campaign_id", dstId);
			cols.put("from_character_id", newFrom);
			cols.put("to_character_id", newTo);
			if (!r.isNull("profile_json")) {
				@SuppressWarnings("unchecked")
				Map<String, Object> prof = (Map<String, Object>) remapper.remapValue(r.map("profile_json"), true);
				if (!pegi18Allowed) {
					prof = stripIntimateRelationshipKeys(prof);
				}
				cols.put("profile_json", prof.isEmpty() ? null : Json.write(prof));
			} else {
				cols.put("profile_json", null);
			}
			cols.put("revision", 0L);
			long newRelId = tx.insert("relationship", cols);
			for (Row re : tx.query("SELECT event_id FROM relationship_event WHERE relationship_id = ? ORDER BY id",
					r.id())) {
				Long newEv = remapper.mapId("event", re.lng("event_id"));
				if (newEv != null) {
					tx.insert("relationship_event", Map.of("relationship_id", newRelId, "event_id", newEv));
				}
			}
			count++;
		}
		return count;
	}

	private static int copyFactions(Tx tx, long srcId, long dstId, RefRemapper remapper) {
		int count = 0;
		for (Row f : tx.query("SELECT * FROM faction WHERE campaign_id = ? ORDER BY id", srcId)) {
			var cols = copyColumns(f, "id", "campaign_id", "visibility_targets_json", "payload_json", "standing_json",
					"agenda_json", "revision");
			cols.put("campaign_id", dstId);
			cols.put("visibility_targets_json", f.isNull("visibility_targets_json") ? null
					: remapper.remapJsonColumn(f.str("visibility_targets_json")));
			cols.put("payload_json", f.isNull("payload_json") ? null : remapper.remapJsonColumn(f.str("payload_json")));
			cols.put("standing_json",
					f.isNull("standing_json") ? null : remapper.remapJsonColumn(f.str("standing_json")));
			cols.put("agenda_json", f.isNull("agenda_json") ? null : remapper.remapJsonColumn(f.str("agenda_json")));
			cols.put("revision", 0L);
			long newId = tx.insert("faction", cols);
			remapper.put("faction", f.id(), newId);
			count++;
		}
		return count;
	}

	private static Map<String, Integer> copyNarrativeAndSupersedeOldLoop(
		Tx tx, long srcId, long dstId, boolean keepOpenQuests, RefRemapper remapper) {
		var counts = new LinkedHashMap<String, Integer>();
		int weCount = 0;
		for (Row we : tx.query("SELECT * FROM world_event WHERE campaign_id = ? ORDER BY id", srcId)) {
			var cols = copyColumns(we, "id", "campaign_id", "visibility_targets_json", "payload_json",
					"affected_refs_json", "revision");
			cols.put("campaign_id", dstId);
			cols.put("visibility_targets_json", we.isNull("visibility_targets_json") ? null
					: remapper.remapJsonColumn(we.str("visibility_targets_json")));
			cols.put("payload_json",
					we.isNull("payload_json") ? null : remapper.remapJsonColumn(we.str("payload_json")));
			cols.put("affected_refs_json",
					we.isNull("affected_refs_json") ? null : remapper.remapJsonColumn(we.str("affected_refs_json")));
			cols.put("revision", 0L);
			long newId = tx.insert("world_event", cols);
			remapper.put("world_event", we.id(), newId);
			weCount++;
		}
		counts.put("world_events", weCount);

		int qCount = 0;
		for (Row q : tx.query("SELECT * FROM quest WHERE campaign_id = ? ORDER BY id", srcId)) {
			var cols = copyColumns(q, "id", "campaign_id", "visibility_targets_json", "payload_json", "status",
					"issuer_character_id", "revision");
			cols.put("campaign_id", dstId);
			cols.put("visibility_targets_json", q.isNull("visibility_targets_json") ? null
					: remapper.remapJsonColumn(q.str("visibility_targets_json")));
			cols.put("payload_json", q.isNull("payload_json") ? null : remapper.remapJsonColumn(q.str("payload_json")));
			String qStatus = q.str("status");
			if (!keepOpenQuests && Set.of("OFFERED", "ACCEPTED").contains(qStatus)) {
				qStatus = "ABANDONED";
			}
			cols.put("status", qStatus);
			cols.put("issuer_character_id", remapper.mapNullable("character", q.lng("issuer_character_id")));
			cols.put("revision", 0L);
			long newId = tx.insert("quest", cols);
			remapper.put("quest", q.id(), newId);
			qCount++;
		}
		counts.put("quests", qCount);

		List<Row> beats = tx.query("SELECT * FROM story_beat WHERE campaign_id = ? ORDER BY id", srcId);
		for (Row b : beats) {
			var cols = copyColumns(b, "id", "campaign_id", "visibility_targets_json", "payload_json", "state",
					"superseded_by_id", "revision");
			cols.put("campaign_id", dstId);
			cols.put("visibility_targets_json", b.isNull("visibility_targets_json") ? null
					: remapper.remapJsonColumn(b.str("visibility_targets_json")));
			cols.put("payload_json", b.isNull("payload_json") ? null : remapper.remapJsonColumn(b.str("payload_json")));
			String bState = b.str("state");
			// Supersede old unfinished story beats so the new campaign runs its own fresh epic adventure loop
			if (Set.of("PLANNED", "AVAILABLE", "BLOCKED").contains(bState)) {
				bState = "SUPERSEDED";
			}
			cols.put("state", bState);
			cols.put("superseded_by_id", null);
			cols.put("revision", 0L);
			long newId = tx.insert("story_beat", cols);
			remapper.put("story_beat", b.id(), newId);
		}
		for (Row b : beats) {
			if (!b.isNull("superseded_by_id")) {
				Long newBeat = remapper.mapId("story_beat", b.id());
				Long newSup = remapper.mapId("story_beat", b.lng("superseded_by_id"));
				if (newBeat != null && newSup != null) {
					tx.update("story_beat", newBeat, Map.of("superseded_by_id", newSup));
				}
			}
		}

		List<Row> seeds = tx.query("SELECT * FROM director_seed WHERE campaign_id = ? ORDER BY id", srcId);
		for (Row s : seeds) {
			var cols = copyColumns(s, "id", "campaign_id", "visibility_targets_json", "payload_json", "state",
					"superseded_by_id", "materialized_character_id", "revision");
			cols.put("campaign_id", dstId);
			cols.put("visibility_targets_json", s.isNull("visibility_targets_json") ? null
					: remapper.remapJsonColumn(s.str("visibility_targets_json")));
			cols.put("payload_json", s.isNull("payload_json") ? null : remapper.remapJsonColumn(s.str("payload_json")));
			String sState = "OPEN".equals(s.str("state")) ? "SUPERSEDED" : s.str("state");
			cols.put("state", sState);
			cols.put("superseded_by_id", null);
			cols.put("materialized_character_id",
					remapper.mapNullable("character", s.lng("materialized_character_id")));
			cols.put("revision", 0L);
			long newId = tx.insert("director_seed", cols);
			remapper.put("seed", s.id(), newId);
		}
		for (Row s : seeds) {
			if (!s.isNull("superseded_by_id")) {
				Long newSeed = remapper.mapId("seed", s.id());
				Long newSup = remapper.mapId("seed", s.lng("superseded_by_id"));
				if (newSeed != null && newSup != null) {
					tx.update("director_seed", newSeed, Map.of("superseded_by_id", newSup));
				}
			}
		}
		// Back-link character.origin_seed_id
		for (var ce : remapper.mapOf("character").entrySet()) {
			Row srcChar = tx.get("character", ce.getKey());
			if (!srcChar.isNull("origin_seed_id")) {
				Long newSeed = remapper.mapId("seed", srcChar.lng("origin_seed_id"));
				if (newSeed != null) {
					tx.update("character", ce.getValue(), Map.of("origin_seed_id", newSeed));
				}
			}
		}
		return counts;
	}

	private static int copyWorldSheetsAndLocationFacts(Tx tx, long srcId, long dstId, RefRemapper remapper) {
		for (Row lf : tx.query("SELECT * FROM location_fact WHERE campaign_id = ? ORDER BY id", srcId)) {
			Long newLoc = remapper.mapId("location", lf.lng("location_id"));
			if (newLoc == null) {
				continue;
			}
			var cols = copyColumns(lf, "id", "campaign_id", "location_id", "target_ref", "fact_json", "sources_json");
			cols.put("campaign_id", dstId);
			cols.put("location_id", newLoc);
			cols.put("target_ref", remapper.remapString(lf.str("target_ref"), false));
			cols.put("fact_json", remapper.remapJsonColumn(lf.str("fact_json")));
			cols.put("sources_json", remapper.remapJsonColumn(lf.str("sources_json")));
			tx.insert("location_fact", cols);
		}

		int sheetCount = 0;
		for (Row ws : tx.query("SELECT * FROM world_sheet WHERE campaign_id = ? ORDER BY id", srcId)) {
			Long newLoc = remapper.mapId("location", ws.lng("location_id"));
			if (newLoc == null) {
				continue;
			}
			var cols = copyColumns(ws, "id", "campaign_id", "location_id", "origin_location_id", "source_ref",
					"revision");
			cols.put("campaign_id", dstId);
			cols.put("location_id", newLoc);
			cols.put("origin_location_id", remapper.mapNullable("location", ws.lng("origin_location_id")));
			cols.put("source_ref", ws.isNull("source_ref") ? null : remapper.remapString(ws.str("source_ref"), false));
			cols.put("revision", 0L);
			long newSheetId = tx.insert("world_sheet", cols);
			remapper.put("sheet", ws.id(), newSheetId);
			sheetCount++;

			for (Row el : tx.query("SELECT * FROM world_element WHERE sheet_id = ? ORDER BY id", ws.id())) {
				var eCols = copyColumns(el, "id", "campaign_id", "sheet_id", "location_id", "connection_id",
						"sources_json", "facts_json", "properties_json", "revision");
				eCols.put("campaign_id", dstId);
				eCols.put("sheet_id", newSheetId);
				eCols.put("location_id", remapper.mapNullable("location", el.lng("location_id")));
				eCols.put("connection_id", remapper.mapNullable("connection", el.lng("connection_id")));
				eCols.put("sources_json", remapper.remapJsonColumn(el.str("sources_json")));
				eCols.put("facts_json", remapper.remapJsonColumn(el.str("facts_json")));
				eCols.put("properties_json", remapper.remapJsonColumn(el.str("properties_json")));
				eCols.put("revision", 0L);
				tx.insert("world_element", eCols);
			}
			for (Row eh : tx.query("SELECT * FROM world_element_history WHERE sheet_id = ? ORDER BY id", ws.id())) {
				var hCols = copyColumns(eh, "id", "campaign_id", "sheet_id");
				hCols.put("campaign_id", dstId);
				hCols.put("sheet_id", newSheetId);
				tx.insert("world_element_history", hCols);
			}
		}
		return sheetCount;
	}

	private static int copyPatrolPlans(Tx tx, long srcId, long dstId, RefRemapper remapper) {
		int count = 0;
		for (Row pp : tx.query("SELECT * FROM patrol_plan WHERE campaign_id = ? ORDER BY id", srcId)) {
			var cols = copyColumns(pp, "id", "campaign_id", "actors_json", "route_json", "properties_json", "region_id",
					"revision");
			cols.put("campaign_id", dstId);
			cols.put("actors_json", remapper.remapJsonColumn(pp.str("actors_json")));
			cols.put("route_json", remapper.remapJsonColumn(pp.str("route_json")));
			cols.put("properties_json", remapper.remapJsonColumn(pp.str("properties_json")));
			cols.put("region_id", remapper.mapNullable("location", pp.lng("region_id")));
			cols.put("revision", 0L);
			long newId = tx.insert("patrol_plan", cols);
			remapper.put("patrol", pp.id(), newId);
			count++;
		}
		return count;
	}

	@SuppressWarnings("unchecked")
	private static int copyAccountsAndCashFlows(Tx tx, long srcId, long dstId, RefRemapper remapper) {
		int accCount = 0;
		for (Row a : tx.query("SELECT * FROM account WHERE campaign_id = ? ORDER BY id", srcId)) {
			var cols = copyColumns(a, "id", "campaign_id", "owner_kind", "owner_id", "revision");
			cols.put("campaign_id", dstId);
			String ok = a.str("owner_kind");
			String ownerType = switch (ok) {
			case "FACTION" -> "faction";
			case "CHARACTER" -> "character";
			case "ESTATE" -> "location";
			default -> null;
			};
			Long newOwner = ownerType == null ? null : remapper.mapNullable(ownerType, a.lng("owner_id"));
			cols.put("owner_kind", ownerType != null && newOwner == null ? "OTHER" : ok);
			cols.put("owner_id", newOwner);
			cols.put("revision", 0L);
			long newAccId = tx.insert("account", cols);
			remapper.put("account", a.id(), newAccId);
			accCount++;
		}

		List<Row> flows = tx.query("SELECT * FROM cash_flow WHERE campaign_id = ? ORDER BY id", srcId);
		for (Row cf : flows) {
			var cols = copyColumns(cf, "id", "campaign_id", "from_ref", "to_ref", "amount_json", "condition_json",
					"created_event_id", "revision");
			cols.put("campaign_id", dstId);
			cols.put("from_ref", cf.isNull("from_ref") ? null : remapper.remapString(cf.str("from_ref"), false));
			cols.put("to_ref", cf.isNull("to_ref") ? null : remapper.remapString(cf.str("to_ref"), false));
			cols.put("amount_json", cf.isNull("amount_json") ? null : remapper.remapJsonColumn(cf.str("amount_json")));
			cols.put("condition_json",
					cf.isNull("condition_json") ? null : remapper.remapJsonColumn(cf.str("condition_json")));
			cols.put("created_event_id", remapper.mapNullable("event", cf.lng("created_event_id")));
			cols.put("revision", 0L);
			long newCfId = tx.insert("cash_flow", cols);
			remapper.put("cash_flow", cf.id(), newCfId);
		}
		// Second pass for cash_flow.amount_json.of_rule integer references
		for (Row cf : flows) {
			if (!cf.isNull("amount_json")) {
				Map<String, Object> amt = (Map<String, Object>) remapper.remapValue(cf.map("amount_json"), false);
				if (amt.get("of_rule") instanceof Number n) {
					Long mappedRule = remapper.mapId("cash_flow", n.longValue());
					if (mappedRule != null) {
						amt.put("of_rule", mappedRule);
						tx.update("cash_flow", remapper.mapId("cash_flow", cf.id()),
								Map.of("amount_json", Json.write(amt)));
					}
				}
			}
			Long newCfId = remapper.mapId("cash_flow", cf.id());
			for (Row run : tx.query("SELECT * FROM cash_flow_run WHERE cash_flow_id = ? ORDER BY id", cf.id())) {
				var rCols = copyColumns(run, "id", "cash_flow_id", "event_id");
				rCols.put("cash_flow_id", newCfId);
				rCols.put("event_id", remapper.mapNullable("event", run.lng("event_id")));
				tx.insert("cash_flow_run", rCols);
			}
		}
		return accCount;
	}

	// =========================================================================
	// Redaction Helpers
	// =========================================================================

	private static Set<Long> matchEventsForRemoval(Tx tx, long campaignId, Map<String, Object> filter) {
		var matched = new LinkedHashSet<Long>();
		String text = str(filter, "text") != null ? str(filter, "text").toLowerCase(Locale.ROOT) : null;
		Set<String> types = new LinkedHashSet<>();
		for (String t : stringList(filter.get("types"))) {
			types.add(t.toUpperCase(Locale.ROOT));
		}
		Set<Long> participants = new LinkedHashSet<>();
		for (String p : stringList(filter.get("participants"))) {
			participants.add(CharacterService.character(tx, campaignId, p).id());
		}
		Long locId = str(filter, "location") != null
				? requireOwned(tx, campaignId, "location", str(filter, "location"), Ref.LOCATION).id() : null;
		Long afterSeq = str(filter, "after_time") != null ? GameTime.parse(str(filter, "after_time")) : null;
		Long beforeSeq = str(filter, "before_time") != null ? GameTime.parse(str(filter, "before_time")) : null;

		if (text == null && types.isEmpty() && participants.isEmpty() && locId == null && afterSeq == null
				&& beforeSeq == null) {
			throw RpgException.invalidArgument(
					"remove_events_matching requires at least one criterion (text, types, participants, location, after_time, before_time).");
		}
		for (Row e : tx.query("SELECT * FROM event WHERE campaign_id = ? ORDER BY id", campaignId)) {
			if (!types.isEmpty() && !types.contains(e.str("type").toUpperCase(Locale.ROOT))) {
				continue;
			}
			if (locId != null && !Objects.equals(e.lng("location_id"), locId)) {
				continue;
			}
			if (afterSeq != null && e.lng("fictional_seq") < afterSeq) {
				continue;
			}
			if (beforeSeq != null && e.lng("fictional_seq") > beforeSeq) {
				continue;
			}
			if (text != null) {
				String hay = (e.str("summary") + " " + (e.isNull("episodic_detail") ? "" : e.str("episodic_detail")))
						.toLowerCase(Locale.ROOT);
				if (!hay.contains(text)) {
					continue;
				}
			}
			if (!participants.isEmpty()) {
				boolean anyActor = tx.query("SELECT character_id FROM event_actor WHERE event_id = ?", e.id()).stream()
						.anyMatch(r -> participants.contains(r.lng("character_id")));
				if (!anyActor) {
					continue;
				}
			}
			matched.add(e.id());
		}
		return matched;
	}

	@SuppressWarnings("unchecked")
	private static void deleteEventCleanly(Tx tx, long campaignId, long eventId) {
		if (tx.find("event", eventId).isEmpty()) {
			return;
		}
		for (Row r : tx.query("SELECT id FROM event_actor WHERE event_id = ?", eventId)) {
			tx.delete("event_actor", r.id());
		}
		for (Row r : tx.query("SELECT id FROM event_causal WHERE event_id = ? OR caused_by_event_id = ?", eventId,
				eventId)) {
			tx.delete("event_causal", r.id());
		}
		for (Row r : tx.query("SELECT id FROM relationship_event WHERE event_id = ?", eventId)) {
			tx.delete("relationship_event", r.id());
		}
		for (Row r : tx.query("SELECT id FROM party_membership WHERE campaign_id = ? AND cause_event_id = ?",
				campaignId, eventId)) {
			tx.update("party_membership", r.id(), cols("cause_event_id", null));
		}
		for (Row r : tx.query("SELECT id FROM cash_flow WHERE campaign_id = ? AND created_event_id = ?", campaignId,
				eventId)) {
			tx.update("cash_flow", r.id(), cols("created_event_id", null));
		}
		for (Row r : tx.query(
				"SELECT r.id FROM cash_flow_run r JOIN cash_flow f ON f.id = r.cash_flow_id WHERE f.campaign_id = ? AND r.event_id = ?",
				campaignId, eventId)) {
			tx.update("cash_flow_run", r.id(), cols("event_id", null));
		}
		String evRef = Ref.of(Ref.EVENT, eventId);
		for (Row c : tx.query("SELECT id, biography_json, intimacy_json FROM character WHERE campaign_id = ?",
				campaignId)) {
			var cols = new LinkedHashMap<String, Object>();
			if (!c.isNull("biography_json") && c.str("biography_json").contains(evRef)) {
				cols.put("biography_json", Json.write(stripResolvedByEvent(c.map("biography_json"), evRef)));
			}
			if (!c.isNull("intimacy_json") && c.str("intimacy_json").contains(evRef)) {
				cols.put("intimacy_json", Json.write(stripResolvedByEvent(c.map("intimacy_json"), evRef)));
			}
			if (!cols.isEmpty()) {
				tx.update("character", c.id(), cols);
			}
		}
		tx.delete("event", eventId);
	}

	@SuppressWarnings("unchecked")
	private static Map<String, Object> stripResolvedByEvent(Map<String, Object> profile, String evRef) {
		var out = new LinkedHashMap<>(profile);
		if (out.get("wants") instanceof List<?> list) {
			var next = new ArrayList<Object>(list.size());
			for (Object o : list) {
				if (o instanceof Map<?, ?> m && evRef.equals(m.get("resolved_by"))) {
					var copy = new LinkedHashMap<String, Object>((Map<String, Object>) m);
					copy.remove("resolved_by");
					next.add(copy);
				} else {
					next.add(o);
				}
			}
			out.put("wants", next);
		}
		return out;
	}

	private static void deleteRelationshipCleanly(Tx tx, long relationshipId) {
		if (tx.find("relationship", relationshipId).isEmpty()) {
			return;
		}
		for (Row re : tx.query("SELECT id FROM relationship_event WHERE relationship_id = ?", relationshipId)) {
			tx.delete("relationship_event", re.id());
		}
		tx.delete("relationship", relationshipId);
	}

	@SuppressWarnings("unchecked")
	private static void upsertRedactedRelationship(
		Tx tx, long campaignId, long fromId, long toId, Map<String, Object> edit) {
		Optional<Row> existing = tx.queryOne(
				"SELECT * FROM relationship WHERE campaign_id = ? AND from_character_id = ? AND to_character_id = ?",
				campaignId, fromId, toId);
		Map<String, Object> dims = existing.isPresent() && !existing.get().isNull("dimensions_json")
				? new LinkedHashMap<>(existing.get().map("dimensions_json")) : new LinkedHashMap<>();
		if (edit.get("dimensions") instanceof Map<?, ?> dm) {
			for (var de : dm.entrySet()) {
				String dk = de.getKey().toString().toLowerCase(Locale.ROOT);
				if (!PartyService.DIMENSIONS.contains(dk)) {
					throw RpgException.invalidArgument(
							"Unknown relationship dimension '" + dk + "'; known: " + PartyService.DIMENSIONS + ".");
				}
				if (de.getValue() == null) {
					dims.remove(dk);
				} else {
					int val = ((Number) de.getValue()).intValue();
					if (val < PartyService.MIN || val > PartyService.MAX) {
						throw RpgException.invalidArgument("Relationship dimension " + dk + " must be between "
								+ PartyService.MIN + " and " + PartyService.MAX + ".");
					}
					dims.put(dk, val);
				}
			}
		}
		String summary = edit.containsKey("summary")
				? (edit.get("summary") == null ? null : edit.get("summary").toString().trim())
				: existing.map(r -> r.str("summary")).orElse(null);

		String profileJson = existing.map(r -> r.str("profile_json")).orElse(null);
		if (Boolean.TRUE.equals(edit.get("clear_profile"))) {
			profileJson = null;
		} else if (edit.get("profile") instanceof Map<?, ?> pm) {
			Map<String, Object> base = (profileJson == null || Boolean.TRUE.equals(pm.get("replace")))
					? new LinkedHashMap<>() : Json.readMap(profileJson);
			var incoming = new LinkedHashMap<String, Object>((Map<String, Object>) pm);
			incoming.remove("replace");
			Object merged = DeepMerge.merge(base, incoming, "profile", x -> x, o -> null);
			Map<String, Object> profMap = (Map<String, Object>) merged;
			if (!Biography.intimacyAllowed(tx, campaignId)) {
				profMap = stripIntimateRelationshipKeys(profMap);
			}
			profileJson = profMap.isEmpty() ? null : Json.write(profMap);
		}

		if (existing.isPresent()) {
			var cols = new LinkedHashMap<String, Object>();
			cols.put("dimensions_json", dims.isEmpty() ? null : Json.write(dims));
			cols.put("summary", summary);
			cols.put("profile_json", profileJson);
			cols.put("revision", existing.get().lng("revision") + 1);
			tx.update("relationship", existing.get().id(), cols);
		} else {
			var cols = new LinkedHashMap<String, Object>();
			cols.put("campaign_id", campaignId);
			cols.put("from_character_id", fromId);
			cols.put("to_character_id", toId);
			cols.put("dimensions_json", dims.isEmpty() ? null : Json.write(dims));
			cols.put("summary", summary);
			cols.put("profile_json", profileJson);
			cols.put("revision", 0L);
			tx.insert("relationship", cols);
		}
	}

	private static void archiveCharacterCleanly(Tx tx, long campaignId, Row c, boolean isSetup) {
		for (Row r : tx.query(
				"SELECT id FROM relationship WHERE campaign_id = ? AND (from_character_id = ? OR to_character_id = ?)",
				campaignId, c.id(), c.id())) {
			deleteRelationshipCleanly(tx, r.id());
		}
		for (Row pm : tx.query(
				"SELECT id FROM party_membership WHERE campaign_id = ? AND character_id = ? AND state IN ('ACTIVE','SEPARATED','GUEST')",
				campaignId, c.id())) {
			tx.update("party_membership", pm.id(), Map.of("state", "ENDED"));
		}
		for (Row ma : tx.query("SELECT id FROM map_actor WHERE campaign_id = ? AND character_id = ?", campaignId,
				c.id())) {
			tx.delete("map_actor", ma.id());
		}
		tx.update("character", c.id(),
				cols("lifecycle", "ARCHIVED", "location_id", null, "revision", c.lng("revision") + 1));
		if (isSetup) {
			Row draftRow = CampaignService.draftRow(tx, campaignId);
			SetupDraft draft = new SetupDraft(draftRow.map("payload_json"));
			String cref = Ref.of(Ref.CHARACTER, c.id());
			boolean changed = false;
			if (cref.equals(draft.payload().get("player_character"))) {
				draft.payload().remove("player_character");
				changed = true;
			}
			if (draft.section("import") != null
					&& draft.section("import").get("party_characters") instanceof List<?> list) {
				List<String> filtered = list.stream().map(Object::toString).filter(s -> !cref.equals(s)).toList();
				if (filtered.size() != list.size()) {
					draft.section("import").put("party_characters", filtered);
					changed = true;
				}
			}
			if (changed) {
				tx.update("campaign_setup_draft", draftRow.id(),
						Map.of("payload_json", Json.write(draft.payload()), "revision", draftRow.lng("revision") + 1));
			}
		}
	}

	@SuppressWarnings("unchecked")
	private void redactCharacter(Tx tx, long campaignId, Row c, Map<String, Object> ce, boolean isSetup) {
		Set<String> mechanicalKeys = Set.of("reset_level", "xp", "life_state", "clear_inventory", "remove_items",
				"grant_starting_equipment", "money_cp", "clear_money", "location");
		if (!isSetup) {
			for (String mk : mechanicalKeys) {
				if (ce.containsKey(mk)) {
					throw RpgException.notAllowed("Mechanical character redaction '" + mk
							+ "' is only permitted during campaign SETUP; in play use character/inventory operations or apply_gm_override.");
				}
			}
		}

		var cols = new LinkedHashMap<String, Object>();
		for (String textField : List.of("name", "description", "appearance", "personality", "backstory", "presentation",
				"alignment")) {
			if (ce.containsKey(textField)) {
				Object v = ce.get(textField);
				cols.put(textField, v == null ? null : ("alignment".equals(textField)
						? v.toString().trim().toUpperCase(Locale.ROOT) : v.toString().trim()));
			}
		}
		if (ce.containsKey("age")) {
			cols.put("age", ce.get("age") == null ? null : ((Number) ce.get("age")).intValue());
		}
		if (ce.containsKey("goals")) {
			cols.put("goals_json", ce.get("goals") == null ? null : Json.write(ce.get("goals")));
		}
		if (ce.containsKey("location")) {
			cols.put("location_id", ce.get("location") == null ? null
					: requireOwned(tx, campaignId, "location", ce.get("location").toString(), Ref.LOCATION).id());
		}

		// Biography & wants redactions
		Map<String, Object> bio = Biography.biography(c);
		boolean bioTouched = false;
		if (Boolean.TRUE.equals(ce.get("clear_biography"))) {
			bio.clear();
			bioTouched = true;
		} else {
			if (Boolean.TRUE.equals(ce.get("clear_timeline"))) {
				bio.remove("timeline");
				bioTouched = true;
			}
			if (Boolean.TRUE.equals(ce.get("clear_wants"))) {
				bio.remove("wants");
				bioTouched = true;
			}
			if (ce.get("remove_wants") != null) {
				Set<String> targets = new LinkedHashSet<>(stringList(ce.get("remove_wants")));
				filterStoredWants(bio, targets);
				bioTouched = true;
			}
			if (ce.get("close_wants") != null) {
				List<Map<String, Object>> closures = stringList(ce.get("close_wants")).stream()
						.map(t -> t.startsWith("want:") ? Map.<String, Object> of("ref", t, "status", "DONE")
								: Map.<String, Object> of("note", t, "status", "DONE"))
						.toList();
				if (!closures.isEmpty()) {
					bio = Biography.merge(tx, campaignId, c.id(), bio, Map.of("wants", closures),
							Biography.BIOGRAPHY_KEYS, "biography");
					bioTouched = true;
				}
			}
			if (ce.get("biography") instanceof Map<?, ?> bm) {
				bio = Biography.merge(tx, campaignId, c.id(), bio, (Map<String, Object>) bm, Biography.BIOGRAPHY_KEYS,
						"biography");
				bioTouched = true;
			}
		}
		if (bioTouched) {
			cols.put("biography_json", bio.isEmpty() ? null : Json.write(bio));
		}

		// Intimacy redactions (including clearing/removing/closing old intimate wants and setting new ones)
		if (Boolean.TRUE.equals(ce.get("clear_intimacy"))) {
			cols.put("intimacy_json", null);
		} else {
			Map<String, Object> intim = Biography.intimacy(c);
			boolean intimTouched = false;
			if (Boolean.TRUE.equals(ce.get("clear_intimate_wants"))) {
				intim.remove("wants");
				intimTouched = true;
			}
			if (ce.get("remove_intimate_wants") != null) {
				Set<String> targets = new LinkedHashSet<>(stringList(ce.get("remove_intimate_wants")));
				filterStoredWants(intim, targets);
				intimTouched = true;
			}
			if (ce.get("close_intimate_wants") != null) {
				if (!Biography.intimacyAllowed(tx, campaignId)) {
					throw RpgException.policyDenied("Intimate profile edits require content_profile PEGI_18.");
				}
				List<Map<String, Object>> closures = stringList(ce.get("close_intimate_wants")).stream()
						.map(t -> t.startsWith("want:") ? Map.<String, Object> of("ref", t, "status", "DONE")
								: Map.<String, Object> of("note", t, "status", "DONE"))
						.toList();
				if (!closures.isEmpty()) {
					intim = Biography.merge(tx, campaignId, c.id(), intim, Map.of("wants", closures),
							Biography.INTIMACY_KEYS, "intimacy");
					intimTouched = true;
				}
			}
			if (ce.get("intimacy") instanceof Map<?, ?> im) {
				if (!Biography.intimacyAllowed(tx, campaignId)) {
					throw RpgException.policyDenied("Intimate profile edits require content_profile PEGI_18.");
				}
				intim = Biography.merge(tx, campaignId, c.id(), intim, (Map<String, Object>) im,
						Biography.INTIMACY_KEYS, "intimacy");
				intimTouched = true;
			}
			if (intimTouched) {
				cols.put("intimacy_json", intim.isEmpty() ? null : Json.write(intim));
			}
		}

		// NPC agenda redactions
		if (Boolean.TRUE.equals(ce.get("clear_agenda"))) {
			cols.put("agenda_json", null);
		} else if (ce.get("agenda") instanceof Map<?, ?> ag) {
			cols.put("agenda_json", ag.isEmpty() ? null : Json.write(ag));
		}

		if (Boolean.TRUE.equals(ce.get("clear_membership_history"))) {
			for (Row pm : tx.query(
					"SELECT id FROM party_membership WHERE campaign_id = ? AND character_id = ? AND state NOT IN ('ACTIVE','SEPARATED','GUEST')",
					campaignId, c.id())) {
				tx.delete("party_membership", pm.id());
			}
		}

		// Mechanical setup redactions: inventory, money, life_state, level/XP
		Map<String, Object> creation = c.isNull("creation_json") ? new LinkedHashMap<>()
				: new LinkedHashMap<>(c.map("creation_json"));
		boolean creationTouched = false;
		if (Boolean.TRUE.equals(ce.get("clear_inventory"))) {
			List<Row> owned = tx.query("WITH RECURSIVE owned(id, depth) AS ("
					+ "SELECT id, 0 FROM inventory_entry WHERE character_id = ? "
					+ "UNION ALL SELECT e.id, o.depth + 1 FROM inventory_entry e JOIN owned o ON e.container_entry_id = o.id"
					+ ") SELECT e.id FROM inventory_entry e JOIN owned o ON e.id = o.id ORDER BY o.depth DESC, e.id DESC",
					c.id());
			for (Row inv : owned) {
				tx.delete("inventory_entry", inv.id());
			}
		} else if (ce.get("remove_items") != null) {
			List<String> targets = stringList(ce.get("remove_items"));
			for (String target : targets) {
				if (target.startsWith("inventory:")) {
					long entryId = Ref.id(target, Ref.INVENTORY);
					tx.find("inventory_entry", entryId).ifPresent(row -> deleteInventorySubtree(tx, row.id()));
				} else {
					String norm = target.trim().toLowerCase(Locale.ROOT);
					for (Row row : tx.query("SELECT * FROM inventory_entry WHERE character_id = ?", c.id())) {
						String cref = row.isNull("content_ref") ? "" : row.str("content_ref").toLowerCase(Locale.ROOT);
						String itemName = row.isNull("content_ref") ? "" : rules.find(row.str("content_ref"))
								.map(d -> d.name().toLowerCase(Locale.ROOT)).orElse("");
						if (cref.equals(norm) || cref.endsWith("/" + norm.replace(' ', '-')) || itemName.equals(norm)) {
							deleteInventorySubtree(tx, row.id());
						}
					}
				}
			}
		}
		if (ce.get("grant_starting_equipment") instanceof Boolean gse) {
			creation.put("grant_starting_equipment", gse);
			creationTouched = true;
		}
		if (Boolean.TRUE.equals(ce.get("clear_money"))) {
			cols.put("money_cp", 0L);
		} else if (ce.get("money_cp") != null) {
			cols.put("money_cp", Money.parseCp(ce.get("money_cp")));
		}

		String effectiveLifeState = c.str("life_state");
		if (ce.get("life_state") instanceof String ls && !ls.isBlank()) {
			effectiveLifeState = ls.trim().toUpperCase(Locale.ROOT);
			if (!Set.of("ALIVE", "DEAD").contains(effectiveLifeState)) {
				throw RpgException.invalidArgument("life_state in REDACT must be ALIVE or DEAD.");
			}
			cols.put("life_state", effectiveLifeState);
			cols.put("death_saves_json", null);
			if ("DEAD".equals(effectiveLifeState)) {
				cols.put("current_hp", 0);
			} else if (!c.isNull("max_hp")) {
				cols.put("current_hp", c.integer("max_hp"));
			}
		}

		Integer resetLevel = ce.get("reset_level") instanceof Number n ? n.intValue() : null;
		if (resetLevel != null) {
			if (resetLevel < 1 || resetLevel > 20) {
				throw RpgException.invalidArgument("reset_level must be between 1 and 20.");
			}
			List<Row> classes = tx.query("SELECT * FROM character_class WHERE character_id = ? ORDER BY id", c.id());
			if (classes.isEmpty()) {
				throw RpgException
						.invalidArgument(Ref.of(Ref.CHARACTER, c.id()) + " has no character_class to reset_level.");
			}
			int currentTotal = classes.stream().mapToInt(r -> r.intOr("level", 1)).sum();
			if (classes.size() == 1) {
				tx.update("character_class", classes.get(0).id(), Map.of("level", resetLevel));
			} else if (resetLevel >= currentTotal) {
				int add = resetLevel - currentTotal;
				Row primary = classes.get(0);
				tx.update("character_class", primary.id(), Map.of("level", primary.intOr("level", 1) + add));
			} else {
				int toTrim = currentTotal - resetLevel;
				for (int i = classes.size() - 1; i >= 0 && toTrim > 0; i--) {
					Row clsRow = classes.get(i);
					int curL = clsRow.intOr("level", 1);
					int minKeep = (i == 0) ? 1 : 0;
					int cut = Math.min(toTrim, curL - minKeep);
					int newL = curL - cut;
					toTrim -= cut;
					if (newL <= 0) {
						tx.delete("character_class", clsRow.id());
					} else if (newL != curL) {
						tx.update("character_class", clsRow.id(), Map.of("level", newL));
					}
				}
			}
			if (!ce.containsKey("xp")) {
				cols.put("xp", (long) rules.xpThreshold(resetLevel));
			}
			// Recompute max_hp cleanly for the new class levels
			SetupDraft draft = new SetupDraft(CampaignService.draftRow(tx, campaignId).map("payload_json"));
			String hpProg = draft.rule("hp_progression", "FIRST_3_MAX");
			int conScore = c.intOr("con_score", 10);
			int conMod = Rules.modifier(conScore);
			int computedMaxHp = 0;
			int charLvlIndex = 0;
			for (Row clsRow : tx.query("SELECT * FROM character_class WHERE character_id = ? ORDER BY id", c.id())) {
				int hitDie = rules.find(clsRow.str("class_ref"))
						.map(d -> ((Number) d.payload().get("hit_die")).intValue()).orElse(8);
				int lvls = clsRow.intOr("level", 1);
				for (int l = 1; l <= lvls; l++) {
					charLvlIndex++;
					int dieGain = (charLvlIndex == 1 || ("FIRST_3_MAX".equals(hpProg) && charLvlIndex <= 3)) ? hitDie
							: (hitDie / 2 + 1);
					computedMaxHp += Math.max(1, dieGain + conMod);
				}
			}
			computedMaxHp += Origins.hpPerLevel(rules, c) * resetLevel;
			cols.put("max_hp", computedMaxHp);
			cols.put("current_hp", "DEAD".equals(effectiveLifeState) ? 0 : computedMaxHp);
		}
		if (ce.get("xp") instanceof Number xpNum) {
			if (xpNum.longValue() < 0) {
				throw RpgException.invalidArgument("xp must be non-negative.");
			}
			cols.put("xp", xpNum.longValue());
		}
		if (creationTouched) {
			cols.put("creation_json", Json.write(creation));
		}

		Row current = tx.get("character", c.id());
		cols.put("revision", current.lng("revision") + 1);
		tx.update("character", c.id(), cols);

		if (resetLevel != null) {
			Row updated = tx.get("character", c.id());
			// Trim spells above new max spell slot level & rebuild resource pools cleanly
			int maxSpellLvl = SpellService.castingOf(tx, rules, updated).map(SpellService.Casting::maxSpellLevel)
					.orElse(0);
			for (Row tr : tx.query(
					"SELECT * FROM character_trait WHERE character_id = ? AND kind IN ('SPELL_KNOWN','SPELL_PREPARED')",
					c.id())) {
				Map<String, Object> tp = tr.isNull("payload_json") ? Map.of() : tr.map("payload_json");
				if (Boolean.TRUE.equals(tp.get("cantrip"))) {
					continue;
				}
				int sl = rules.find(tr.str("content_ref")).map(d -> ((Number) d.payload().get("level")).intValue())
						.orElse(1);
				if (sl > maxSpellLvl && Origins.SOURCE_CLASS.equals(Origins.sourceOf(tr))) {
					tx.delete("character_trait", tr.id());
				}
			}
			for (Row rs : tx.query("SELECT id FROM resource_state WHERE character_id = ?", c.id())) {
				tx.delete("resource_state", rs.id());
			}
			tx.insert("resource_state", Map.of("character_id", c.id(), "resource_ref", RestService.HIT_DICE, "current",
					resetLevel, "max", resetLevel, "recharge", "LONG_REST"));
			SpellService.initializeSlots(tx, rules, updated);
			Origins.initializeResources(tx, rules, updated);
		}
	}

	private static void deleteInventorySubtree(Tx tx, long rootEntryId) {
		List<Row> sub = tx.query("WITH RECURSIVE sub(id, depth) AS ("
				+ "SELECT id, 0 FROM inventory_entry WHERE id = ? "
				+ "UNION ALL SELECT e.id, s.depth + 1 FROM inventory_entry e JOIN sub s ON e.container_entry_id = s.id"
				+ ") SELECT id FROM sub ORDER BY depth DESC, id DESC", rootEntryId);
		for (Row r : sub) {
			tx.delete("inventory_entry", r.id());
		}
	}

	private static void deleteLocationCleanly(Tx tx, long campaignId, long rootLocId) {
		List<Row> sub = tx.query(
				"WITH RECURSIVE sub(id, depth) AS (" + "SELECT id, 0 FROM location WHERE id = ? AND campaign_id = ? "
						+ "UNION ALL SELECT l.id, s.depth + 1 FROM location l JOIN sub s ON l.parent_id = s.id"
						+ ") SELECT id FROM sub ORDER BY depth DESC, id DESC",
				rootLocId, campaignId);
		for (Row locRow : sub) {
			long lid = locRow.id();
			for (Row c : tx.query("SELECT id FROM character WHERE campaign_id = ? AND location_id = ?", campaignId,
					lid)) {
				tx.update("character", c.id(), cols("location_id", null));
			}
			for (Row e : tx.query("SELECT id FROM event WHERE campaign_id = ? AND location_id = ?", campaignId, lid)) {
				tx.update("event", e.id(), cols("location_id", null));
			}
			for (Row lf : tx.query("SELECT id FROM location_fact WHERE location_id = ?", lid)) {
				tx.delete("location_fact", lf.id());
			}
			for (Row conn : tx.query(
					"SELECT id FROM location_connection WHERE campaign_id = ? AND (location_a_id = ? OR location_b_id = ?)",
					campaignId, lid, lid)) {
				for (Row we : tx.query("SELECT id FROM world_element WHERE connection_id = ?", conn.id())) {
					tx.update("world_element", we.id(), cols("connection_id", null));
				}
				tx.delete("location_connection", conn.id());
			}
			for (Row we : tx.query("SELECT id FROM world_element WHERE location_id = ?", lid)) {
				tx.update("world_element", we.id(), cols("location_id", null));
			}
			for (Row ws : tx.query("SELECT id FROM world_sheet WHERE campaign_id = ? AND location_id = ?", campaignId,
					lid)) {
				for (Row eh : tx.query("SELECT id FROM world_element_history WHERE sheet_id = ?", ws.id())) {
					tx.delete("world_element_history", eh.id());
				}
				for (Row we : tx.query("SELECT id FROM world_element WHERE sheet_id = ?", ws.id())) {
					tx.delete("world_element", we.id());
				}
				tx.delete("world_sheet", ws.id());
			}
			for (Row inv : tx.query("SELECT id FROM inventory_entry WHERE location_id = ?", lid)) {
				deleteInventorySubtree(tx, inv.id());
			}
			tx.delete("location", lid);
		}
	}

	private static Map<String, Object> stripIntimateRelationshipKeys(Map<String, Object> profile) {
		var out = new LinkedHashMap<String, Object>();
		for (var e : profile.entrySet()) {
			if (!INTIMATE_RELATIONSHIP_KEYS.contains(e.getKey().toLowerCase(Locale.ROOT))) {
				out.put(e.getKey(), e.getValue());
			}
		}
		return out;
	}

	// =========================================================================
	// Reference Remapper & Utility Helpers
	// =========================================================================

	private static final class RefRemapper {
		private final Tx tx;
		private final long srcCampaignId;
		private final Map<String, Map<Long, Long>> idMaps = new LinkedHashMap<>();
		private final Map<Long, String> srcCharNames = new LinkedHashMap<>();
		private final Map<Long, String> srcLocNames = new LinkedHashMap<>();

		RefRemapper(Tx tx, long srcCampaignId) {
			this.tx = tx;
			this.srcCampaignId = srcCampaignId;
			for (Row c : tx.query("SELECT id, name FROM character WHERE campaign_id = ?", srcCampaignId)) {
				if (!c.isNull("name")) {
					srcCharNames.put(c.id(), c.str("name"));
				}
			}
			for (Row l : tx.query("SELECT id, name FROM location WHERE campaign_id = ?", srcCampaignId)) {
				srcLocNames.put(l.id(), l.str("name"));
			}
		}

		void put(String type, long oldId, long newId) {
			idMaps.computeIfAbsent(type.toLowerCase(Locale.ROOT), k -> new LinkedHashMap<>()).put(oldId, newId);
		}

		Long mapId(String type, long oldId) {
			Map<Long, Long> m = idMaps.get(type.toLowerCase(Locale.ROOT));
			return m == null ? null : m.get(oldId);
		}

		Long mapNullable(String type, Long oldId) {
			return oldId == null ? null : mapId(type, oldId);
		}

		Map<Long, Long> mapOf(String type) {
			return idMaps.getOrDefault(type.toLowerCase(Locale.ROOT), Map.of());
		}

		boolean hasTarget(String type, long targetId) {
			return mapOf(type).containsValue(targetId);
		}

		Map<String, Map<String, String>> publicRefMap() {
			var out = new LinkedHashMap<String, Map<String, String>>();
			for (var e : idMaps.entrySet()) {
				if (e.getValue().isEmpty()) {
					continue;
				}
				var m = new LinkedHashMap<String, String>();
				for (var idPair : e.getValue().entrySet()) {
					m.put(e.getKey() + ":" + idPair.getKey(), e.getKey() + ":" + idPair.getValue());
				}
				out.put(e.getKey(), m);
			}
			return out;
		}

		String remapJsonColumn(String rawJson) {
			if (rawJson == null || rawJson.isBlank()) {
				return rawJson;
			}
			String trimmed = rawJson.trim();
			if (trimmed.startsWith("{")) {
				return Json.write(remapValue(Json.readMap(trimmed), false));
			}
			if (trimmed.startsWith("[")) {
				return Json.write(remapValue(Json.readList(trimmed), false));
			}
			return remapString(rawJson, false);
		}

		Object remapValue(Object val, boolean replaceUnmappedWithNames) {
			if (val instanceof Map<?, ?> m) {
				var out = new LinkedHashMap<String, Object>();
				for (var e : m.entrySet()) {
					String key = remapString(String.valueOf(e.getKey()), replaceUnmappedWithNames);
					out.put(key, remapValue(e.getValue(), replaceUnmappedWithNames));
				}
				return out;
			}
			if (val instanceof List<?> list) {
				var out = new ArrayList<Object>(list.size());
				for (Object item : list) {
					out.add(remapValue(item, replaceUnmappedWithNames));
				}
				return out;
			}
			if (val instanceof String s) {
				return remapString(s, replaceUnmappedWithNames);
			}
			return val;
		}

		String remapString(String s, boolean replaceUnmappedWithNames) {
			if (s == null || s.indexOf(':') < 0) {
				return s;
			}
			Matcher m = TYPED_REF_TOKEN.matcher(s);
			if (!m.find()) {
				return s;
			}
			var sb = new StringBuilder();
			int last = 0;
			do {
				sb.append(s, last, m.start());
				String rawPrefix = m.group(1);
				String normPrefix = rawPrefix.toLowerCase(Locale.ROOT);
				long oldId = Long.parseLong(m.group(2));
				Long newId = mapId(normPrefix, oldId);
				if (newId != null) {
					sb.append(rawPrefix).append(':').append(newId);
				} else if (replaceUnmappedWithNames && "character".equals(normPrefix)
						&& srcCharNames.containsKey(oldId)) {
					sb.append(srcCharNames.get(oldId));
				} else if (replaceUnmappedWithNames && "location".equals(normPrefix)
						&& srcLocNames.containsKey(oldId)) {
					sb.append(srcLocNames.get(oldId));
				} else {
					sb.append(m.group(0));
				}
				last = m.end();
			} while (m.find());
			sb.append(s, last, s.length());
			return sb.toString();
		}
	}

	private static Map<String, Object> copyColumns(Row row, String ... excluded) {
		Set<String> skip = Set.of(excluded);
		var cols = new LinkedHashMap<String, Object>();
		for (var e : row.asMap().entrySet()) {
			if (!skip.contains(e.getKey())) {
				cols.put(e.getKey(), e.getValue());
			}
		}
		return cols;
	}

	private static Row requireOwned(Tx tx, long campaignId, String table, String refText, String expectedPrefix) {
		long id = Ref.id(refText, expectedPrefix);
		Row row = tx.find(table, id).orElseThrow(() -> RpgException.notFound(refText));
		if (row.lng("campaign_id") == null || row.lng("campaign_id") != campaignId) {
			throw RpgException.invalidArgument(refText + " belongs to another campaign.");
		}
		return row;
	}

	@SuppressWarnings("unchecked")
	private static Map<String, Object> requireMap(Object o, String path) {
		if (!(o instanceof Map<?, ?> m)) {
			throw RpgException.invalidArgument(path + " must be an object.");
		}
		return (Map<String, Object>) m;
	}

	private static String reqStr(Map<String, Object> m, String key) {
		String s = str(m, key);
		if (s == null) {
			throw RpgException.invalidArgument("Missing required field '" + key + "'.");
		}
		return s;
	}

	private static String str(Map<String, Object> m, String key) {
		Object v = m.get(key);
		if (v == null || v.toString().isBlank()) {
			return null;
		}
		return v.toString().trim();
	}

	private static boolean optBool(Map<String, Object> m, String key, boolean def) {
		Object v = m.get(key);
		return v instanceof Boolean b ? b : def;
	}

	private static List<String> stringList(Object v) {
		if (v == null) {
			return List.of();
		}
		if (v instanceof List<?> l) {
			return l.stream().filter(Objects::nonNull).map(o -> o.toString().trim()).filter(s -> !s.isEmpty()).toList();
		}
		String single = v.toString().trim();
		return single.isEmpty() ? List.of() : List.of(single);
	}

	@SuppressWarnings("unchecked")
	private static void filterStoredWants(Map<String, Object> aggregate, Set<String> targets) {
		if (!(aggregate.get("wants") instanceof List<?> rawList) || targets.isEmpty()) {
			return;
		}
		var kept = new ArrayList<Object>();
		for (Object item : rawList) {
			String ref = null;
			String note = null;
			if (item instanceof Map<?, ?> wm) {
				if (wm.get("ref") != null) {
					ref = wm.get("ref").toString();
				} else if (wm.get("_engine") instanceof Map<?, ?> eng && eng.get("ref") != null) {
					ref = eng.get("ref").toString();
				}
				if (wm.get("note") != null) {
					note = wm.get("note").toString();
				}
			} else if (item != null) {
				note = item.toString();
			}
			final String wantNote = note;
			boolean remove = (ref != null && targets.contains(ref))
					|| (wantNote != null && targets.stream().anyMatch(wantNote::equalsIgnoreCase));
			if (!remove) {
				kept.add(item);
			}
		}
		if (kept.isEmpty()) {
			aggregate.remove("wants");
		} else {
			aggregate.put("wants", kept);
		}
	}

	private static String insertSealedChronicle(Tx tx, long campaignId, Map<String, Object> cm, boolean isSetup) {
		String kind = str(cm, "kind") == null ? "CHAPTER" : str(cm, "kind").toUpperCase(Locale.ROOT);
		if (!Set.of("CHAPTER", "SYNOPSIS").contains(kind)) {
			throw RpgException.invalidArgument("add_chronicles[].kind must be CHAPTER or SYNOPSIS.");
		}
		String summary = reqStr(cm, "summary");
		int maxChars = "SYNOPSIS".equals(kind) ? ChronicleService.SYNOPSIS_MAX_CHARS
				: ChronicleService.CHAPTER_MAX_CHARS;
		if (summary.length() > maxChars) {
			throw RpgException
					.invalidArgument("add_chronicles[] " + kind + " exceeds " + maxChars + " character ceiling.");
		}
		long defaultSeq = tx.queryOne("SELECT seq FROM game_clock WHERE campaign_id = ?", campaignId)
				.map(r -> r.lng("seq")).orElseGet(() -> {
					if (isSetup) {
						Map<String, Object> imp = new SetupDraft(
								CampaignService.draftRow(tx, campaignId).map("payload_json")).section("import");
						if (imp != null && imp.get("source_clock_seq") instanceof Number n) {
							return n.longValue();
						}
					}
					return 8 * 60L;
				});

		long maxEventJournal = tx
				.queryOne("SELECT COALESCE(MAX(recorded_journal_id), 0) AS m FROM event WHERE campaign_id = ?",
						campaignId)
				.map(r -> r.lng("m")).orElse(0L);
		long toJournal = Math.max(maxEventJournal, tx.journalId());

		var cols = new LinkedHashMap<String, Object>();
		cols.put("campaign_id", campaignId);
		cols.put("kind", kind);
		cols.put("title", str(cm, "title"));
		cols.put("summary", summary);
		cols.put("written_seq", defaultSeq);
		cols.put("written_time", GameTime.render(defaultSeq));
		cols.put("written_at", Instant.now().toString());
		cols.put("superseded", 0);

		if ("CHAPTER".equals(kind)) {
			long lastCovered = tx.queryOne(
					"SELECT COALESCE(MAX(to_journal_id), 0) AS m FROM chronicle WHERE campaign_id = ? AND kind = 'CHAPTER'",
					campaignId).map(r -> r.lng("m")).orElse(0L);
			List<Row> uncoveredEvents = tx.query(
					"SELECT fictional_seq, summary FROM event WHERE campaign_id = ? AND recorded_journal_id > ? ORDER BY id",
					campaignId, lastCovered);
			long fromSeq = uncoveredEvents.isEmpty() ? defaultSeq
					: uncoveredEvents.stream().mapToLong(r -> r.lng("fictional_seq")).min().orElse(defaultSeq);
			long toSeq = uncoveredEvents.isEmpty() ? defaultSeq
					: uncoveredEvents.stream().mapToLong(r -> r.lng("fictional_seq")).max().orElse(defaultSeq);
			cols.put("from_journal_id", lastCovered);
			cols.put("to_journal_id", Math.max(lastCovered, toJournal));
			cols.put("from_seq", fromSeq);
			cols.put("to_seq", toSeq);
			cols.put("from_time", GameTime.render(fromSeq));
			cols.put("to_time", GameTime.render(toSeq));
			cols.put("events_covered", uncoveredEvents.size());
			cols.put("chars_covered",
					uncoveredEvents.stream().mapToLong(r -> r.isNull("summary") ? 0 : r.str("summary").length()).sum());
		} else {
			tx.queryOne("SELECT id FROM chronicle WHERE campaign_id = ? AND kind = 'SYNOPSIS' AND superseded = 0",
					campaignId).ifPresent(prev -> tx.update("chronicle", prev.id(), Map.of("superseded", 1)));
			List<Row> chapters = tx.query(
					"SELECT * FROM chronicle WHERE campaign_id = ? AND kind = 'CHAPTER' AND superseded = 0 ORDER BY id",
					campaignId);
			long fromSeq = chapters.isEmpty() ? defaultSeq : chapters.getFirst().lng("from_seq");
			long toSeq = chapters.isEmpty() ? defaultSeq : chapters.getLast().lng("to_seq");
			long fromJournal = chapters.isEmpty() ? 0L : chapters.getFirst().lng("from_journal_id");
			long endJournal = chapters.isEmpty() ? toJournal
					: Math.max(toJournal, chapters.getLast().lng("to_journal_id"));
			cols.put("from_journal_id", fromJournal);
			cols.put("to_journal_id", endJournal);
			cols.put("from_seq", fromSeq);
			cols.put("to_seq", toSeq);
			cols.put("from_time", GameTime.render(fromSeq));
			cols.put("to_time", GameTime.render(toSeq));
			cols.put("events_covered", chapters.stream().mapToLong(c -> c.lng("events_covered")).sum());
			cols.put("chars_covered", chapters.stream().mapToLong(c -> c.lng("chars_covered")).sum());
			cols.put("covers_json", Json.write(chapters.stream().map(Row::id).toList()));
		}
		long id = tx.insert("chronicle", cols);
		return "chronicle:" + id;
	}

	@SuppressWarnings("unchecked")
	private static void applyLoreRetirement(
		Tx tx, long campaignId, Object retireThemesRaw, Object resolvedLoreRaw, boolean isSetup) {
		List<String> newThemes = stringList(retireThemesRaw);
		if (isSetup) {
			Row draftRow = CampaignService.draftRow(tx, campaignId);
			SetupDraft draft = new SetupDraft(draftRow.map("payload_json"));
			Map<String, Object> imp = draft.sectionOrCreate("import");
			if (!newThemes.isEmpty()) {
				var merged = new ArrayList<String>(stringList(imp.get("retired_themes")));
				for (String t : newThemes) {
					if (!merged.contains(t)) {
						merged.add(t);
					}
				}
				imp.put("retired_themes", merged);
			}
			if (resolvedLoreRaw != null) {
				imp.put("resolved_lore", resolvedLoreRaw);
			}
			tx.update("campaign_setup_draft", draftRow.id(),
					Map.of("payload_json", Json.write(draft.payload()), "revision", draftRow.lng("revision") + 1));
		} else {
			Row campaign = tx.get("campaign", campaignId);
			Map<String, Object> adv = campaign.isNull("adventure_json") ? new LinkedHashMap<>()
					: new LinkedHashMap<>(campaign.map("adventure_json"));
			Map<String, Object> prefs = campaign.isNull("preferences_json") ? new LinkedHashMap<>()
					: new LinkedHashMap<>(campaign.map("preferences_json"));
			if (!newThemes.isEmpty()) {
				var merged = new ArrayList<String>(stringList(adv.get("retired_themes")));
				for (String t : newThemes) {
					if (!merged.contains(t)) {
						merged.add(t);
					}
				}
				adv.put("retired_themes", merged);
				Map<String, Object> exp = prefs.get("experience") instanceof Map<?, ?> em
						? new LinkedHashMap<>((Map<String, Object>) em) : new LinkedHashMap<>();
				var excluded = new ArrayList<String>(stringList(exp.get("excluded_themes")));
				for (String t : newThemes) {
					if (!excluded.contains(t)) {
						excluded.add(t);
					}
				}
				exp.put("excluded_themes", excluded);
				prefs.put("experience", exp);
			}
			if (resolvedLoreRaw != null) {
				adv.put("resolved_lore", resolvedLoreRaw);
			}
			tx.update("campaign", campaignId,
					Map.of("adventure_json", Json.write(adv), "preferences_json", Json.write(prefs)));
		}
	}

	private static Map<String, Object> cols(Object ... kv) {
		var m = new LinkedHashMap<String, Object>();
		for (int i = 0; i + 1 < kv.length; i += 2) {
			m.put(String.valueOf(kv[i]), kv[i + 1]);
		}
		return m;
	}

	private static void audit(
		Tx tx, long campaignId, String kind, String reason, Map<String, Object> before, Map<String, Object> after) {
		var cols = new LinkedHashMap<String, Object>();
		cols.put("campaign_id", campaignId);
		cols.put("kind", kind);
		cols.put("actor", "player");
		cols.put("provenance", "PLAYER");
		cols.put("reason", reason);
		cols.put("before_json", Json.write(before));
		cols.put("after_json", Json.write(after));
		cols.put("recorded_at", Instant.now().toString());
		tx.rawInsert("audit_record", cols);
	}
}
