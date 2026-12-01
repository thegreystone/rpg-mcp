package se.hirt.mcp.rpg.maps;

import se.hirt.mcp.rpg.content.RulesData;
import se.hirt.mcp.rpg.maps.carto.WorldMapService;
import se.hirt.mcp.rpg.persistence.Row;
import se.hirt.mcp.rpg.persistence.Tx;
import se.hirt.mcp.rpg.protocol.Json;
import se.hirt.mcp.rpg.protocol.Ref;

import java.util.*;

/**
 * Campaign setup initialization and session-bootstrap resume bridge for declarative vector
 * {@code world_map} sheets (with one-time idempotent conversion of legacy 0.3.0 {@code REGION}
 * maps/drafts).
 */
public final class WorldMapPreparation {

	private WorldMapPreparation() {
	}

	public static Map<String, Object> initialize(
		Tx tx, RulesData rules, long campaignId, long openingId, Map<String, Object> adventure) {
		if (adventure != null && adventure.get("world_map") instanceof Map<?, ?> authored) {
			Map<String, Object> spec = object(Json.readMap(Json.write(authored)));
			Row campaign = tx.get("campaign", campaignId);
			return WorldMapService.createFromAdventureInTx(tx, campaign, openingId, spec);
		}
		List<Row> existingSheets = tx.query("SELECT * FROM world_sheet WHERE campaign_id = ? ORDER BY id LIMIT 16",
				campaignId);
		if (!existingSheets.isEmpty()) {
			return map("status", "AVAILABLE", "sheets", summarizeSheets(existingSheets));
		}
		return map("status", "SHEET_NEEDED", "next_operation", "world_map:FACTS", "suggested_operations",
				List.of("world_map:FACTS", "world_map:SHEET"), "note",
				"No world map sheet yet. Call world_map:FACTS on the campaign region, then author a sheet with world_map:SHEET and world_map:PUT.");
	}

	/**
	 * Mutating bootstrap resume: lists existing {@code world_sheet}s, runs idempotent legacy
	 * {@code REGION} conversion once if unconverted legacy maps/drafts exist, or returns
	 * {@code SHEET_NEEDED}. Never creates a legacy {@code REGION} preparation.
	 */
	public static Map<String, Object> resume(Tx tx, long campaignId) {
		List<Row> sheets = tx.query("SELECT * FROM world_sheet WHERE campaign_id = ? ORDER BY id LIMIT 16", campaignId);
		if (!sheets.isEmpty()) {
			return map("status", "AVAILABLE", "sheets", summarizeSheets(sheets), "audience", "GM");
		}
		boolean hasLegacy = tx.count("SELECT COUNT(*) FROM map_scene WHERE campaign_id = ? AND kind = 'REGION'",
				campaignId) > 0
				|| tx.count(
						"SELECT COUNT(*) FROM map_preparation WHERE campaign_id = ? AND kind = 'REGION' AND status <> 'PUBLISHED'",
						campaignId) > 0;
		if (hasLegacy) {
			Row campaign = tx.get("campaign", campaignId);
			WorldMapService.convertAllLegacyInTx(tx, campaign);
			List<Row> converted = tx.query("SELECT * FROM world_sheet WHERE campaign_id = ? ORDER BY id LIMIT 16",
					campaignId);
			return map("status", "AVAILABLE", "converted_from_legacy", true, "sheets", summarizeSheets(converted),
					"audience", "GM");
		}
		return map("status", "SHEET_NEEDED", "next_operation", "world_map:FACTS", "suggested_operations",
				List.of("world_map:FACTS", "world_map:SHEET"), "note",
				"No world map sheet yet. Call world_map:FACTS on the campaign region, then author a sheet with world_map:SHEET and world_map:PUT.",
				"audience", "GM");
	}

	private static List<Map<String, Object>> summarizeSheets(List<Row> sheets) {
		var out = new ArrayList<Map<String, Object>>(sheets.size());
		for (Row s : sheets) {
			Map<String, Object> title = s.map("title_json");
			out.add(map("sheet", Ref.of(Ref.SHEET, s.id()), "location_ref", Ref.of(Ref.LOCATION, s.lng("location_id")),
					"scale", s.str("scale"), "unit", s.str("unit"), "title", title.getOrDefault("text", ""), "status",
					s.str("status"), "revision", s.lng("revision")));
		}
		return out;
	}

	public static List<Map<String, Object>> coverage(Tx tx, long campaignId, long locationId) {
		List<Long> ancestors = se.hirt.mcp.rpg.world.WorldService.lineage(tx, locationId);
		var result = new ArrayList<Map<String, Object>>();
		for (Row scene : tx.query(
				"SELECT * FROM map_scene WHERE campaign_id=? AND kind IN ('DUNGEON','SCENE') ORDER BY id LIMIT 256",
				campaignId))
			if (!scene.isNull("location_id") && ancestors.contains(scene.lng("location_id")))
				result.add(map("map", "map:" + scene.id(), "name", scene.str("name"), "kind", scene.str("kind"),
						"ready_for_entry", true));
		return result;
	}

	public static boolean hasPlayableCoverage(Tx tx, long campaignId, long locationId) {
		return !coverage(tx, campaignId, locationId).isEmpty();
	}

	public static Map<String, Object> pendingEntry(Tx tx, long campaignId, long locationId) {
		List<Long> ancestors = se.hirt.mcp.rpg.world.WorldService.lineage(tx, locationId);
		for (Row prep : tx.query(
				"SELECT * FROM map_preparation WHERE campaign_id=? AND kind <> 'REGION' AND status='ACCEPTED' AND published_map_id IS NULL ORDER BY id",
				campaignId))
			if ((!prep.isNull("location_id") && ancestors.contains(prep.lng("location_id")))
					|| prep.map("reference_map_json").values().contains("location:" + locationId))
				return map("kind", "MAP_PREPARATION_REQUIRED", "preparation", "preparation:" + prep.id(), "revision",
						prep.lng("revision"), "name", prep.str("name"), "ready_for_entry", false, "next_operation",
						"map_preparation:REVISE", "authoring_choices",
						List.of("Supply authored geometry preserving the accepted commitments.",
								"Optionally request generate_layout for basic fitting assistance."));
		return Map.of();
	}

	/**
	 * Compact cold-resume orientation; actor positions and journey progress outrank a graph
	 * departure node.
	 */
	public static Map<String, Object> currentContext(Tx tx, long campaignId) {
		Row campaign = tx.get("campaign", campaignId);
		var result = new LinkedHashMap<String, Object>();
		Map<String, Object> travel = se.hirt.mcp.rpg.world.TravelJourneyService.stateInTx(tx, campaignId);
		result.put("journey", travel);
		var placements = new ArrayList<Map<String, Object>>();
		var maps = new LinkedHashMap<Long, Map<String, Object>>();
		for (Row actor : tx.query(
				"SELECT a.*,c.name AS character_name FROM map_actor a JOIN character c ON c.id=a.character_id WHERE a.campaign_id=? AND (EXISTS(SELECT 1 FROM player_control_assignment p WHERE p.character_id=a.character_id AND p.active=1) OR EXISTS(SELECT 1 FROM party_membership p WHERE p.character_id=a.character_id AND p.state IN ('ACTIVE','SEPARATED','GUEST'))) ORDER BY a.character_id LIMIT 32",
				campaignId)) {
			Row scene = tx.get("map_scene", actor.lng("scene_id"));
			maps.putIfAbsent(scene.id(), map("map", "map:" + scene.id(), "name", scene.str("name"), "kind",
					scene.str("kind"), "next_operation", "map_play:CONTEXT"));
			placements.add(map("character", "character:" + actor.lng("character_id"), "name",
					actor.str("character_name"), "map", "map:" + scene.id(), "level", actor.intOr("level", 0), "x_ft",
					actor.get("x_ft"), "y_ft", actor.get("y_ft")));
		}
		if (maps.isEmpty() && !campaign.isNull("current_location_id"))
			for (var scene : coverage(tx, campaignId, campaign.lng("current_location_id")))
				maps.put(se.hirt.mcp.rpg.protocol.Ref.id(scene.get("map").toString(), "map"), scene);
		result.put("maps", new ArrayList<>(maps.values()));
		result.put("party_placements", placements);
		result.put("status", Boolean.TRUE.equals(travel.get("active")) ? "TRAVELING"
				: maps.isEmpty() ? "SEMANTIC_LOCATION" : "LOCAL_MAP_AVAILABLE");
		if (!campaign.isNull("current_location_id")) {
			result.put("location_ref", "location:" + campaign.lng("current_location_id"));
			Map<String, Object> pending = pendingEntry(tx, campaignId, campaign.lng("current_location_id"));
			if (!pending.isEmpty())
				result.put("preparation_required", pending);
		}
		return result;
	}

	private static Map<String, Object> object(Object value) {
		return value instanceof Map<?, ?> m ? copyMap(m) : new LinkedHashMap<>();
	}

	private static Map<String, Object> copyMap(Map<?, ?> raw) {
		var out = new LinkedHashMap<String, Object>();
		raw.forEach((k, v) -> out.put(String.valueOf(k), v));
		return out;
	}

	private static Map<String, Object> map(Object ... kv) {
		var out = new LinkedHashMap<String, Object>();
		for (int i = 0; i + 1 < kv.length; i += 2) {
			out.put(String.valueOf(kv[i]), kv[i + 1]);
		}
		return out;
	}
}
