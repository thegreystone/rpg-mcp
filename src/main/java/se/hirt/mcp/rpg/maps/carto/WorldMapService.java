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
package se.hirt.mcp.rpg.maps.carto;

import se.hirt.mcp.rpg.harness.Harness;
import se.hirt.mcp.rpg.maps.PngCodec;
import se.hirt.mcp.rpg.maps.PngCodec.Raster;
import se.hirt.mcp.rpg.maps.carto.CartoGeometry.ExtentFt;
import se.hirt.mcp.rpg.maps.carto.CartoSchema.GeometryForm;
import se.hirt.mcp.rpg.maps.carto.CartoSchema.KindSpec;
import se.hirt.mcp.rpg.maps.carto.CartoSchema.Scale;
import se.hirt.mcp.rpg.maps.carto.CartoSchema.Unit;
import se.hirt.mcp.rpg.maps.carto.SvgWriter.TextMode;
import se.hirt.mcp.rpg.persistence.Database;
import se.hirt.mcp.rpg.persistence.Row;
import se.hirt.mcp.rpg.persistence.Tx;
import se.hirt.mcp.rpg.protocol.Json;
import se.hirt.mcp.rpg.protocol.Ref;
import se.hirt.mcp.rpg.protocol.RpgException;
import se.hirt.mcp.rpg.protocol.Violation;
import se.hirt.mcp.rpg.session.GameTime;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Storage, validation, fact collection, checking and rendering facade for declarative vector
 * {@code world_map} sheets (Steps 1.2–1.6).
 */
public final class WorldMapService {

	private final Database db;
	private final Path dataDirectory;

	public WorldMapService(Database db, Path dataDirectory) {
		this.db = db;
		this.dataDirectory = dataDirectory.toAbsolutePath().normalize();
	}

	public Path dataDirectory() {
		return dataDirectory;
	}

	// =========================================================================
	// SCHEMA
	// =========================================================================

	public Map<String, Object> schema(String kind) {
		if (kind == null || kind.isBlank()) {
			return CartoSchema.overview();
		}
		return CartoSchema.describeKind(kind);
	}

	// =========================================================================
	// SHEET (create or update)
	// =========================================================================

	public Map<String, Object> sheet(String operationId, String campaignRef, Map<String, Object> params) {
		long cid = Ref.id(campaignRef, Ref.CAMPAIGN);
		Map<String, Object> safe = params == null ? Collections.emptyMap() : params;
		var mutation = Database.Mutation.of("world_map_sheet", cid, operationId, "GM", safe);
		return db.mutate(mutation, tx -> {
			Row campaign = Harness.requireMutation(tx, campaignRef, "world_map_sheet");
			return upsertSheetInTx(tx, campaign, safe);
		});
	}

	Map<String, Object> upsertSheetInTx(Tx tx, Row campaign, Map<String, Object> params) {
		String fromLegacy = str(params, "from_legacy");
		if (fromLegacy != null && !fromLegacy.isBlank()) {
			return convertLegacyInTx(tx, campaign, fromLegacy.trim());
		}
		String sheetRef = str(params, "sheet");
		Long expectedRev = optLong(params, "expected_revision");

		if (sheetRef != null && !sheetRef.isBlank()) {
			return updateSheetInTx(tx, campaign, sheetRef, expectedRev, params);
		}
		return createSheetInTx(tx, campaign, params);
	}

	// =========================================================================
	// Adventure Initialization & Idempotent Legacy REGION Conversion (Step 1.6)
	// =========================================================================

	/**
	 * Creates a declarative vector sheet (and optional initial elements) from
	 * {@code adventure.world_map} during campaign setup, using the exact same validation as
	 * {@code world_map:SHEET} + {@code world_map:PUT}.
	 */
	public static Map<String, Object> createFromAdventureInTx(
		Tx tx, Row campaign, long openingId, Map<String, Object> worldMapSpec) {
		if (!(worldMapSpec.get("sheet") instanceof Map<?, ?> rawSheet)) {
			throw RpgException.validation(List.of(new Violation("adventure.world_map", "LEGACY_FORMAT",
					"adventure.world_map must use the declarative {sheet: {...}, elements: [...]} form (see world_map:SCHEMA); 0.3.0 REGION documents are no longer accepted.")));
		}
		var sheetParams = new LinkedHashMap<String, Object>();
		for (var e : rawSheet.entrySet()) {
			sheetParams.put(String.valueOf(e.getKey()), e.getValue());
		}
		// Default location_ref to opening location's ancestor REGION (or openingId) when omitted
		if (sheetParams.get("location_ref") == null && sheetParams.get("location") == null) {
			long defaultLoc = findRegionOrSelf(tx, openingId);
			sheetParams.put("location_ref", Ref.of(Ref.LOCATION, defaultLoc));
		}
		if (sheetParams.get("origin") == null) {
			sheetParams.put("origin", Ref.of(Ref.LOCATION, openingId));
		}
		if (sheetParams.get("status") == null) {
			sheetParams.put("status", "LIVE");
		}
		WorldMapService svc = new WorldMapService(null, Path.of("."));
		Map<String, Object> created = svc.createSheetInTx(tx, campaign, sheetParams);
		String sheetRef = String.valueOf(created.get("sheet"));
		int putCount = 0;
		if (worldMapSpec.get("elements") instanceof List<?> elems && !elems.isEmpty()) {
			var elemMaps = new ArrayList<Map<String, Object>>(elems.size());
			for (Object o : elems) {
				if (o instanceof Map<?, ?> em) {
					var m = new LinkedHashMap<String, Object>();
					for (var entry : em.entrySet()) {
						m.put(String.valueOf(entry.getKey()), entry.getValue());
					}
					elemMaps.add(m);
				}
			}
			var putParams = new LinkedHashMap<String, Object>();
			putParams.put("sheet", sheetRef);
			putParams.put("elements", elemMaps);
			Map<String, Object> putAck = svc.putInTx(tx, campaign, putParams, false);
			putCount = putAck.get("added") instanceof Number n ? n.intValue() : elemMaps.size();
			created = new LinkedHashMap<>(created);
			created.put("revision", putAck.get("revision"));
			created.put("elements_added", putCount);
		}
		return created;
	}

	/**
	 * Converts all unconverted legacy {@code REGION} maps ({@code map_scene} -> {@code LIVE} sheet)
	 * and drafts ({@code map_preparation} -> {@code DRAFT} sheet) in the campaign idempotently.
	 * Leaves campaign clock, positions, and party knowledge untouched.
	 */
	public static List<Map<String, Object>> convertAllLegacyInTx(Tx tx, Row campaign) {
		long cid = campaign.id();
		var converted = new ArrayList<Map<String, Object>>();
		for (Row scene : tx.query("SELECT * FROM map_scene WHERE campaign_id = ? AND kind = 'REGION' ORDER BY id",
				cid)) {
			converted.add(convertLegacyInTx(tx, campaign, Ref.of(Ref.MAP, scene.id())));
		}
		for (Row prep : tx.query(
				"SELECT * FROM map_preparation WHERE campaign_id = ? AND kind = 'REGION' AND status <> 'PUBLISHED' ORDER BY id",
				cid)) {
			converted.add(convertLegacyInTx(tx, campaign, Ref.of(Ref.PREPARATION, prep.id())));
		}
		return converted;
	}

	/**
	 * Idempotently converts one legacy {@code map:N} (published {@code REGION} scene ->
	 * {@code LIVE} sheet) or {@code preparation:N} (unpublished {@code REGION} draft ->
	 * {@code DRAFT} sheet) into a declarative {@code world_sheet}, keyed by
	 * {@code world_sheet.source_ref}.
	 */
	public static Map<String, Object> convertLegacyInTx(Tx tx, Row campaign, String sourceRef) {
		long cid = campaign.id();
		Optional<Row> existing = tx.queryOne("SELECT * FROM world_sheet WHERE campaign_id = ? AND source_ref = ?", cid,
				sourceRef);
		if (existing.isPresent()) {
			var out = new LinkedHashMap<String, Object>(sheetSummary(existing.get()));
			out.put("converted", false);
			out.put("already_converted", true);
			out.put("source_ref", sourceRef);
			out.put("meta", compactMeta(campaign));
			return out;
		}
		if (sourceRef.startsWith(Ref.MAP + ":")) {
			long mapId = Ref.id(sourceRef, Ref.MAP);
			Row scene = tx.find("map_scene", mapId).orElseThrow(() -> RpgException.notFound("Legacy map " + sourceRef));
			if (scene.lng("campaign_id") != cid || !"REGION".equals(scene.str("kind"))) {
				throw RpgException.validation(List.of(new Violation("from_legacy", "INVALID_LEGACY_SOURCE",
						sourceRef + " is not a REGION map in this campaign.")));
			}
			return convertLegacySceneInTx(tx, campaign, scene, sourceRef);
		}
		if (sourceRef.startsWith(Ref.PREPARATION + ":")) {
			long prepId = Ref.id(sourceRef, Ref.PREPARATION);
			Row prep = tx.find("map_preparation", prepId)
					.orElseThrow(() -> RpgException.notFound("Legacy preparation " + sourceRef));
			if (prep.lng("campaign_id") != cid || !"REGION".equals(prep.str("kind"))) {
				throw RpgException.validation(List.of(new Violation("from_legacy", "INVALID_LEGACY_SOURCE",
						sourceRef + " is not a REGION preparation in this campaign.")));
			}
			return convertLegacyPreparationInTx(tx, campaign, prep, sourceRef);
		}
		throw RpgException.validation(List.of(new Violation("from_legacy", "INVALID_LEGACY_SOURCE",
				"from_legacy must be 'map:N' or 'preparation:N'; got '" + sourceRef + "'.")));
	}

	private static Map<String, Object> convertLegacySceneInTx(Tx tx, Row campaign, Row scene, String sourceRef) {
		long cid = campaign.id();
		Long atlasId = scene.lng("atlas_id");
		Row atlas = atlasId == null ? null : tx.find("map_atlas", atlasId).orElse(null);
		Map<String, Object> doc = scene.map("document_json");
		double[] bounds = readBoundsArray(doc.get("bounds_ft"));

		long sheetLocId = resolveLegacySheetLocationId(tx, cid, scene.lng("location_id"), campaign);
		List<Row> features = atlasId == null ? List.of() : tx
				.query("SELECT * FROM map_feature WHERE campaign_id = ? AND atlas_id = ? ORDER BY id", cid, atlasId);

		// Determine origin in legacy atlas feet: feature bound to sheet location (or current location), else first point, else bounds center
		double[] originFt = null;
		Long originLocId = null;
		String originName = "";
		Long curLocId = campaign.lng("current_location_id");
		for (Row f : features) {
			Map<String, Object> props = f.map("properties_json");
			if (isLegacyDraftApprox(f.str("feature_key"), props)) {
				continue;
			}
			Map<String, Object> g = f.map("geometry_json");
			if (!"POINT".equalsIgnoreCase(String.valueOf(g.get("type")))) {
				continue;
			}
			double[] pt = readRawPair(g.get("coordinates"));
			if (pt == null) {
				continue;
			}
			String gref = f.str("graph_ref");
			Long floc = parseLocationRefId(gref);
			String fName = legacyFeatureName(tx, f, props, floc);
			if (floc != null && (floc.equals(sheetLocId) || floc.equals(curLocId))) {
				originFt = pt;
				originLocId = floc;
				originName = fName;
				break;
			}
			if (originFt == null) {
				originFt = pt;
				originLocId = floc;
				originName = fName;
			}
		}
		if (originFt == null) {
			originFt = new double[] {bounds[0] + bounds[2] * 0.5, bounds[1] + bounds[3] * 0.5};
			Row locRow = tx.find("location", sheetLocId).orElse(null);
			originLocId = sheetLocId;
			originName = locRow != null ? locRow.str("name") : scene.str("name");
		}

		// Check if another LIVE COUNTRY sheet already exists for this location; if so keep DRAFT to avoid conflict
		String status = tx.queryOne(
				"SELECT id FROM world_sheet WHERE campaign_id = ? AND location_id = ? AND scale = 'COUNTRY' AND status = 'LIVE'",
				cid, sheetLocId).isEmpty() ? "LIVE" : "DRAFT";

		Double lat = atlas != null && !atlas.isNull("origin_latitude")
				? ((Number) atlas.get("origin_latitude")).doubleValue() : null;
		Double lon = atlas != null && !atlas.isNull("origin_longitude")
				? ((Number) atlas.get("origin_longitude")).doubleValue() : null;
		double radiusM = atlas != null && !atlas.isNull("world_radius_m")
				? ((Number) atlas.get("world_radius_m")).doubleValue() : 6_371_000.0;
		Map<String, Object> climate = atlas == null ? Collections.emptyMap() : atlas.map("climate_json");

		var pendingElements = new ArrayList<Map<String, Object>>();
		double minX = bounds[0] - originFt[0];
		double maxX = bounds[0] + bounds[2] - originFt[0];
		double minY = bounds[1] - originFt[1];
		double maxY = bounds[1] + bounds[3] - originFt[1];

		Set<String> usedKeys = new LinkedHashSet<>();
		Set<Long> placedLocs = new LinkedHashSet<>();
		for (Row f : features) {
			Map<String, Object> props = f.map("properties_json");
			if (isLegacyDraftApprox(f.str("feature_key"), props)) {
				continue;
			}
			Map<String, Object> g = f.map("geometry_json");
			String gType = String.valueOf(g.get("type")).toUpperCase(Locale.ROOT);
			String rawKind = f.str("kind");
			String key = uniqueSlug(f.str("feature_key"), usedKeys);
			String vis = "GM_ONLY".equalsIgnoreCase(str(props, "visibility")) ? "GM_ONLY" : "PARTY_KNOWN";
			String gref = f.str("graph_ref");
			Long locId = parseLocationRefId(gref);
			Long connId = parseConnectionRefId(gref);
			String fName = legacyFeatureName(tx, f, props, locId);

			Map<String, Object> built = buildConvertedElement(key, rawKind, fName, gType, g.get("coordinates"),
					originFt, locId, connId, vis, props);
			if (built != null) {
				if (locId != null) {
					placedLocs.add(locId);
				}
				pendingElements.add(built);
				double[] bb = (double[]) built.remove("_bb");
				if (bb != null) {
					minX = Math.min(minX, bb[0]);
					minY = Math.min(minY, bb[1]);
					maxX = Math.max(maxX, bb[2]);
					maxY = Math.max(maxY, bb[3]);
				}
			}
		}

		// Also include non-draft places from scene document_json.rooms not already in map_feature
		for (Map<String, Object> r : readListOfMaps(doc.get("rooms"))) {
			if (isLegacyDraftApprox(str(r, "key"), r)) {
				continue;
			}
			Long locId = parseLocationRefId(str(r, "location_ref"));
			if (locId != null && placedLocs.contains(locId)) {
				continue;
			}
			Object ptObj = r.get("point_ft");
			if (ptObj == null) {
				continue;
			}
			String key = uniqueSlug(str(r, "key"), usedKeys);
			Map<String, Object> built = buildConvertedElement(key, "SETTLEMENT", str(r, "name"), "POINT", ptObj,
					originFt, locId, null, "PARTY_KNOWN", r);
			if (built != null) {
				if (locId != null) {
					placedLocs.add(locId);
				}
				pendingElements.add(built);
				double[] bb = (double[]) built.remove("_bb");
				if (bb != null) {
					minX = Math.min(minX, bb[0]);
					minY = Math.min(minY, bb[1]);
					maxX = Math.max(maxX, bb[2]);
					maxY = Math.max(maxY, bb[3]);
				}
			}
		}

		ExtentFt ext = padExtentFt(minX, maxX, minY, maxY);
		return persistConvertedSheetInTx(tx, campaign, sheetLocId, originLocId, originName, scene.str("name"), ext, lat,
				lon, radiusM, climate, sourceRef, status, pendingElements);
	}

	private static Map<String, Object> convertLegacyPreparationInTx(Tx tx, Row campaign, Row prep, String sourceRef) {
		long cid = campaign.id();
		Map<String, Object> payload = prep.map("payload_json");
		Map<String, Object> geomObj = optMap(payload, "geometry");
		double[] bounds = readBoundsArray(geomObj == null ? null : geomObj.get("bounds_ft"));
		long sheetLocId = resolveLegacySheetLocationId(tx, cid, prep.lng("location_id"), campaign);

		List<Map<String, Object>> rooms = readListOfMaps(payload.get("rooms"));
		List<Map<String, Object>> features = readListOfMaps(payload.get("features"));
		List<Map<String, Object>> conns = readListOfMaps(payload.get("connections"));
		Map<String, Long> roomLocByKey = new LinkedHashMap<>();
		Map<String, Long> connIdByKey = new LinkedHashMap<>();
		for (Map<String, Object> r : rooms) {
			String rk = str(r, "key");
			Long lid = parseLocationRefId(str(r, "location_ref"));
			if (rk != null && lid != null) {
				roomLocByKey.put(rk, lid);
			}
		}
		for (Map<String, Object> c : conns) {
			String ck = str(c, "key");
			Long cidVal = parseConnectionRefId(str(c, "connection_ref"));
			if (ck != null && cidVal != null) {
				connIdByKey.put(ck, cidVal);
			}
		}

		// Pick origin from non-draft room bound to sheetLocId / current location, else first non-draft room, else bounds center
		double[] originFt = null;
		Long originLocId = null;
		String originName = "";
		Long curLocId = campaign.lng("current_location_id");
		for (Map<String, Object> r : rooms) {
			if (isLegacyDraftApprox(str(r, "key"), r)) {
				continue;
			}
			double[] pt = readRawPair(r.get("point_ft"));
			if (pt == null) {
				continue;
			}
			Long lid = parseLocationRefId(str(r, "location_ref"));
			if (lid != null && (lid.equals(sheetLocId) || lid.equals(curLocId))) {
				originFt = pt;
				originLocId = lid;
				originName = str(r, "name") == null ? "" : str(r, "name");
				break;
			}
			if (originFt == null) {
				originFt = pt;
				originLocId = lid;
				originName = str(r, "name") == null ? "" : str(r, "name");
			}
		}
		if (originFt == null) {
			originFt = new double[] {bounds[0] + bounds[2] * 0.5, bounds[1] + bounds[3] * 0.5};
			Row locRow = tx.find("location", sheetLocId).orElse(null);
			originLocId = sheetLocId;
			originName = locRow != null ? locRow.str("name") : prep.str("name");
		}

		Map<String, Object> atlasObj = optMap(payload, "atlas");
		Double lat = atlasObj != null ? num(atlasObj.get("origin_latitude")) : null;
		Double lon = atlasObj != null ? num(atlasObj.get("origin_longitude")) : null;
		double radiusM = atlasObj != null && num(atlasObj.get("world_radius_m")) != null
				? num(atlasObj.get("world_radius_m")) : 6_371_000.0;
		Map<String, Object> climate = optMap(payload, "climate");
		if (climate == null) {
			climate = Collections.emptyMap();
		}

		var pendingElements = new ArrayList<Map<String, Object>>();
		double minX = bounds[0] - originFt[0];
		double maxX = bounds[0] + bounds[2] - originFt[0];
		double minY = bounds[1] - originFt[1];
		double maxY = bounds[1] + bounds[3] - originFt[1];

		Set<String> usedKeys = new LinkedHashSet<>();
		Set<Long> placedLocs = new LinkedHashSet<>();

		for (Map<String, Object> f : features) {
			if (isLegacyDraftApprox(str(f, "key"), f)) {
				continue;
			}
			String key = uniqueSlug(str(f, "key"), usedKeys);
			String rawKind = str(f, "kind");
			String vis = "GM_ONLY".equalsIgnoreCase(str(f, "visibility")) ? "GM_ONLY" : "PARTY_KNOWN";
			String gref = str(f, "graph_ref");
			Long locId = parseLocationRefId(gref);
			if (locId == null && gref != null) {
				locId = roomLocByKey.get(gref);
			}
			Long connId = parseConnectionRefId(gref);
			if (connId == null && gref != null) {
				connId = connIdByKey.get(gref);
			}
			String gType;
			Object coords;
			if (f.get("point_ft") != null) {
				gType = "POINT";
				coords = f.get("point_ft");
			} else if (f.get("path_ft") != null) {
				gType = "PATH";
				coords = f.get("path_ft");
			} else if (f.get("polygon_ft") != null) {
				gType = "POLYGON";
				coords = f.get("polygon_ft");
			} else {
				continue;
			}
			Map<String, Object> built = buildConvertedElement(key, rawKind, str(f, "name"), gType, coords, originFt,
					locId, connId, vis, f);
			if (built != null) {
				if (locId != null) {
					placedLocs.add(locId);
				}
				pendingElements.add(built);
				double[] bb = (double[]) built.remove("_bb");
				if (bb != null) {
					minX = Math.min(minX, bb[0]);
					minY = Math.min(minY, bb[1]);
					maxX = Math.max(maxX, bb[2]);
					maxY = Math.max(maxY, bb[3]);
				}
			}
		}

		// Also convert non-draft rooms that did not already have a matching feature
		for (Map<String, Object> r : rooms) {
			if (isLegacyDraftApprox(str(r, "key"), r)) {
				continue;
			}
			Long locId = parseLocationRefId(str(r, "location_ref"));
			if (locId != null && placedLocs.contains(locId)) {
				continue;
			}
			if (r.get("point_ft") == null) {
				continue;
			}
			String key = uniqueSlug(str(r, "key"), usedKeys);
			Map<String, Object> built = buildConvertedElement(key, "SETTLEMENT", str(r, "name"), "POINT",
					r.get("point_ft"), originFt, locId, null, "PARTY_KNOWN", r);
			if (built != null) {
				pendingElements.add(built);
				double[] bb = (double[]) built.remove("_bb");
				if (bb != null) {
					minX = Math.min(minX, bb[0]);
					minY = Math.min(minY, bb[1]);
					maxX = Math.max(maxX, bb[2]);
					maxY = Math.max(maxY, bb[3]);
				}
			}
		}

		ExtentFt ext = padExtentFt(minX, maxX, minY, maxY);
		return persistConvertedSheetInTx(tx, campaign, sheetLocId, originLocId, originName, prep.str("name"), ext, lat,
				lon, radiusM, climate, sourceRef, "DRAFT", pendingElements);
	}

	private static Map<String, Object> persistConvertedSheetInTx(
		Tx tx, Row campaign, long sheetLocId, Long originLocId, String originName, String titleText, ExtentFt ext,
		Double lat, Double lon, double radiusM, Map<String, Object> climate, String sourceRef, String status,
		List<Map<String, Object>> elements) {
		long cid = campaign.id();
		var titleMap = new LinkedHashMap<String, Object>();
		titleMap.put("text", titleText == null || titleText.isBlank() ? "World Map" : titleText);
		titleMap.put("position", "AUTO");

		var cols = new LinkedHashMap<String, Object>();
		cols.put("campaign_id", cid);
		cols.put("location_id", sheetLocId);
		cols.put("scale", "COUNTRY");
		cols.put("unit", "MILE");
		cols.put("origin_location_id", originLocId);
		cols.put("origin_name", originName == null ? "" : originName);
		cols.put("extent_ft_json", Json.write(ext.toFeetMap()));
		cols.put("title_json", Json.write(titleMap));
		cols.put("compass", "AUTO");
		cols.put("scale_bar", "IN_TITLE");
		cols.put("style_json", "{}");
		cols.put("origin_latitude", lat);
		cols.put("origin_longitude", lon);
		cols.put("world_radius_m", radiusM);
		cols.put("climate_json", Json.write(climate == null ? Collections.emptyMap() : climate));
		cols.put("source_ref", sourceRef);
		cols.put("status", status);
		cols.put("revision", 1L);

		long sheetId = tx.insert("world_sheet", cols);
		long clockSeq = currentClockSeq(tx, cid);
		int currentDay = (int) (clockSeq / GameTime.MINUTES_PER_DAY + 1L);
		for (Map<String, Object> el : elements) {
			el.put("campaign_id", cid);
			el.put("sheet_id", sheetId);
			tx.insert("world_element", el);
			var h = new LinkedHashMap<String, Object>();
			h.put("campaign_id", cid);
			h.put("sheet_id", sheetId);
			h.put("element_key", el.get("element_key"));
			h.put("change_kind", "CREATED");
			h.put("status", "STANDING");
			h.put("since_day", null);
			h.put("recorded_day", currentDay);
			h.put("recorded_seq", clockSeq);
			tx.insert("world_element_history", h);
		}
		String sheetRef = Ref.of(Ref.SHEET, sheetId);
		tx.touched(sheetRef, 1L);

		Row created = tx.get("world_sheet", sheetId);
		var out = new LinkedHashMap<String, Object>(sheetSummary(created));
		out.put("converted", true);
		out.put("source_ref", sourceRef);
		out.put("elements_converted", elements.size());
		out.put("meta", compactMeta(campaign));
		return enforceMutationBudget(out);
	}

	private static Map<String, Object> buildConvertedElement(
		String key, String rawKind, String rawName, String gType, Object rawCoords, double[] originFt, Long locId,
		Long connId, String vis, Map<String, Object> props) {
		String kind = mapLegacyKind(rawKind, gType);
		if (kind == null) {
			return null;
		}
		KindSpec ks = CartoSchema.kind(kind);
		if (ks == null) {
			return null;
		}
		String name = rawName == null ? "" : rawName.trim();
		if (ks.requiresName() && name.isBlank()) {
			name = key;
		}
		GeometryForm form;
		var geomFt = new LinkedHashMap<String, Object>();
		double[] bb;
		if ("POINT".equals(gType)) {
			double[] pt = readRawPair(rawCoords);
			if (pt == null) {
				return null;
			}
			double x = pt[0] - originFt[0];
			double y = pt[1] - originFt[1];
			form = GeometryForm.AT;
			geomFt.put("at", List.of(x, y));
			bb = new double[] {x, y, x, y};
		} else if ("PATH".equals(gType) || "POLYGON".equals(gType)) {
			List<List<Double>> pts = readRawPairList(rawCoords, originFt);
			int minPts = "POLYGON".equals(gType) ? 3 : 2;
			if (pts.size() < minPts) {
				return null;
			}
			form = "POLYGON".equals(gType) ? GeometryForm.OUTLINE : GeometryForm.PATH;
			geomFt.put(form.field(), pts);
			geomFt.put("curve", "STRAIGHT");
			geomFt.put("roughen", 0.0);
			double minX = Double.POSITIVE_INFINITY;
			double minY = Double.POSITIVE_INFINITY;
			double maxX = Double.NEGATIVE_INFINITY;
			double maxY = Double.NEGATIVE_INFINITY;
			for (List<Double> p : pts) {
				minX = Math.min(minX, p.get(0));
				minY = Math.min(minY, p.get(1));
				maxX = Math.max(maxX, p.get(0));
				maxY = Math.max(maxY, p.get(1));
			}
			bb = new double[] {minX, minY, maxX, maxY};
		} else {
			return null;
		}
		if (!ks.forms().contains(form)) {
			return null;
		}

		var elProps = new LinkedHashMap<String, Object>();
		if (props != null && props.get("width_ft") instanceof Number w && w.doubleValue() > 0.0) {
			elProps.put("width_ft", w.doubleValue());
		}
		if ("COAST".equals(kind)) {
			elProps.put("land_has_ft", List.of(0.0, 0.0));
		}

		var rowCols = new LinkedHashMap<String, Object>();
		rowCols.put("element_key", key);
		rowCols.put("kind", kind);
		rowCols.put("name", name);
		rowCols.put("short_name", null);
		rowCols.put("geometry_form", form.name());
		rowCols.put("geometry_ft_json", Json.write(geomFt));
		rowCols.put("location_id", locId);
		rowCols.put("connection_id", connId);
		rowCols.put("origin", "ASSUMED");
		rowCols.put("sources_json", "[]");
		rowCols.put("rank", ks.defaultRank());
		rowCols.put("visibility", vis);
		rowCols.put("population", null);
		rowCols.put("facts_json", "[]");
		rowCols.put("label_json", "{}");
		rowCols.put("properties_json", Json.write(elProps));
		rowCols.put("status", "STANDING");
		rowCols.put("since_day", null);
		rowCols.put("until_day", null);
		rowCols.put("due_day", null);
		rowCols.put("due_label", null);
		rowCols.put("character_text", null);
		rowCols.put("accept_json", "[]");
		rowCols.put("revision", 1L);
		rowCols.put("_bb", bb);
		return rowCols;
	}

	private static String mapLegacyKind(String rawKind, String gType) {
		String k = rawKind == null ? "" : rawKind.trim().toUpperCase(Locale.ROOT);
		if ("POINT".equals(gType)) {
			return switch (k) {
			case "CITY", "TOWN", "VILLAGE", "HAMLET", "MANOR", "INN", "LANDMARK", "RUIN", "BARROW", "STONE", "QUARRY",
					"BRIDGE", "FORD", "FERRY" ->
				k;
			case "SETTLEMENT" -> "TOWN";
			case "SITE", "DUNGEON", "WORLD_POI", "POI", "BUILDING", "AREA" -> "LANDMARK";
			default -> "LANDMARK";
			};
		}
		if ("PATH".equals(gType)) {
			return switch (k) {
			case "ROAD", "ROUTE", "HIGHWAY" -> "ROAD";
			case "TRACK", "TRAIL", "PATH" -> "TRACK";
			case "RIVER" -> "RIVER";
			case "STREAM", "CREEK", "BROOK" -> "STREAM";
			case "SEA_ROUTE", "SEA_LANE" -> "SEA_LANE";
			case "COAST", "COASTLINE" -> "COAST";
			default -> "ROAD";
			};
		}
		if ("POLYGON".equals(gType)) {
			return switch (k) {
			case "FOREST", "WOOD", "WOODS" -> "FOREST";
			case "HILL", "HILLS" -> "HILLS";
			case "MOUNTAIN", "MOUNTAINS" -> "MOUNTAINS";
			case "MARSH", "SWAMP", "FEN", "BOG" -> "MARSH";
			case "MOOR" -> "MOOR";
			case "HEATH" -> "HEATH";
			case "FIELD", "FARMLAND", "GRASSLAND", "MEADOW" -> "FARMLAND";
			case "LAKE" -> "LAKE";
			case "ISLAND" -> "ISLAND";
			case "SALT_FLAT" -> "SALT_FLAT";
			case "DESERT" -> "DESERT";
			case "SAVANNAH", "SAVANNA" -> "SAVANNAH";
			case "JUNGLE", "RAINFOREST" -> "JUNGLE";
			case "STEPPE", "PRAIRIE", "PLAINS" -> "STEPPE";
			case "BADLANDS", "MESA", "CANYON" -> "BADLANDS";
			case "ASHLAND", "ASHLANDS", "WASTELAND" -> "ASHLAND";
			case "TUNDRA" -> "TUNDRA";
			case "GLACIER" -> "GLACIER";
			default -> null; // omit raw legacy OCEAN/SEA/WATER backdrop boxes without COAST
			};
		}
		return null;
	}

	private static String legacyFeatureName(Tx tx, Row f, Map<String, Object> props, Long locId) {
		String name = str(props, "name");
		if (name != null && !name.isBlank()) {
			return name;
		}
		if (locId != null) {
			Row loc = tx.find("location", locId).orElse(null);
			if (loc != null && loc.str("name") != null && !loc.str("name").isBlank()) {
				return loc.str("name");
			}
		}
		return f.str("feature_key");
	}

	private static boolean isLegacyDraftApprox(String key, Map<String, Object> props) {
		if (props != null) {
			if ("DRAFT_APPROXIMATION".equalsIgnoreCase(String.valueOf(props.get("coordinate_precision")))) {
				return true;
			}
			if (Boolean.TRUE.equals(props.get("approximate")) && key != null
					&& key.matches("existing-(route-)?[0-9]+")) {
				return true;
			}
		}
		return false;
	}

	private static long resolveLegacySheetLocationId(Tx tx, long cid, Long candidate, Row campaign) {
		if (candidate != null && tx.find("location", candidate).isPresent()) {
			return candidate;
		}
		Long cur = campaign.lng("current_location_id");
		if (cur != null) {
			return findRegionOrSelf(tx, cur);
		}
		return tx.queryOne(
				"SELECT id FROM location WHERE campaign_id = ? ORDER BY CASE WHEN kind = 'REGION' THEN 0 ELSE 1 END, id LIMIT 1",
				cid).map(Row::id)
				.orElseThrow(() -> RpgException.invalidArgument("Campaign has no location for sheet."));
	}

	private static long findRegionOrSelf(Tx tx, long locId) {
		Row cur = tx.find("location", locId).orElse(null);
		Set<Long> seen = new LinkedHashSet<>();
		while (cur != null && seen.add(cur.id())) {
			if ("REGION".equals(cur.str("kind"))) {
				return cur.id();
			}
			if (cur.isNull("parent_id")) {
				break;
			}
			cur = tx.find("location", cur.lng("parent_id")).orElse(null);
		}
		return locId;
	}

	private static double[] readBoundsArray(Object raw) {
		if (raw instanceof List<?> b && b.size() == 4 && b.get(0) instanceof Number x && b.get(1) instanceof Number y
				&& b.get(2) instanceof Number w && b.get(3) instanceof Number h) {
			return new double[] {x.doubleValue(), y.doubleValue(), Math.max(5280.0, w.doubleValue()),
					Math.max(5280.0, h.doubleValue())};
		}
		return new double[] {0.0, 0.0, 52800.0, 52800.0};
	}

	private static double[] readRawPair(Object raw) {
		if (raw instanceof List<?> pt && pt.size() >= 2 && pt.get(0) instanceof Number x
				&& pt.get(1) instanceof Number y) {
			return new double[] {x.doubleValue(), y.doubleValue()};
		}
		return null;
	}

	private static List<List<Double>> readRawPairList(Object raw, double[] originFt) {
		var out = new ArrayList<List<Double>>();
		if (raw instanceof List<?> list) {
			for (Object item : list) {
				double[] p = readRawPair(item);
				if (p != null) {
					out.add(List.of(p[0] - originFt[0], p[1] - originFt[1]));
				}
			}
		}
		return out;
	}

	private static List<Map<String, Object>> readListOfMaps(Object raw) {
		var out = new ArrayList<Map<String, Object>>();
		if (raw instanceof List<?> list) {
			for (Object item : list) {
				if (item instanceof Map<?, ?> m) {
					var copy = new LinkedHashMap<String, Object>();
					for (var e : m.entrySet()) {
						copy.put(String.valueOf(e.getKey()), e.getValue());
					}
					out.add(copy);
				}
			}
		}
		return out;
	}

	private static Long parseLocationRefId(String ref) {
		if (ref != null && ref.startsWith(Ref.LOCATION + ":")) {
			try {
				return Ref.id(ref, Ref.LOCATION);
			} catch (RuntimeException ignored) {
			}
		}
		return null;
	}

	private static Long parseConnectionRefId(String ref) {
		if (ref != null && ref.startsWith(Ref.CONNECTION + ":")) {
			try {
				return Ref.id(ref, Ref.CONNECTION);
			} catch (RuntimeException ignored) {
			}
		}
		return null;
	}

	private static String uniqueSlug(String raw, Set<String> used) {
		String base = (raw == null || raw.isBlank() ? "el" : raw.trim().toLowerCase(Locale.ROOT))
				.replaceAll("[^a-z0-9._:-]+", "-").replaceAll("^-+|-+$", "");
		if (base.isEmpty()) {
			base = "el";
		}
		String cand = base;
		int n = 2;
		while (!used.add(cand)) {
			cand = base + "-" + (n++);
		}
		return cand;
	}

	private static ExtentFt padExtentFt(double minX, double maxX, double minY, double maxY) {
		double w = Math.max(5280.0, maxX - minX);
		double h = Math.max(5280.0, maxY - minY);
		double padX = Math.max(1320.0, w * 0.05);
		double padY = Math.max(1320.0, h * 0.05);
		return new ExtentFt(minX - padX, maxX + padX, minY - padY, maxY + padY);
	}

	private Map<String, Object> createSheetInTx(Tx tx, Row campaign, Map<String, Object> params) {
		long cid = campaign.id();
		var violations = new ArrayList<Violation>();

		// Optional multi-tile neighbor anchor: adjacent_to: {sheet: "sheet:N", side: "NORTH"|"SOUTH"|"EAST"|"WEST"}
		Row neighborSheet = null;
		String neighborSide = null;
		if (params.get("adjacent_to") instanceof Map<?, ?> adjRaw) {
			String nRef = adjRaw.get("sheet") instanceof String s ? s.trim() : null;
			String nSide = adjRaw.get("side") instanceof String s ? s.trim().toUpperCase(Locale.ROOT) : null;
			if (nRef == null || nRef.isBlank()) {
				violations.add(new Violation("adjacent_to.sheet", "REQUIRED",
						"adjacent_to.sheet is required (e.g. 'sheet:1')."));
			} else {
				try {
					neighborSheet = requireSheet(tx, cid, nRef);
				} catch (RpgException e) {
					violations.add(new Violation("adjacent_to.sheet", "NOT_FOUND", e.getMessage()));
				}
			}
			if (nSide == null || !List.of("NORTH", "SOUTH", "EAST", "WEST", "N", "S", "E", "W").contains(nSide)) {
				violations.add(new Violation("adjacent_to.side", "INVALID_ENUM",
						"adjacent_to.side must be NORTH, SOUTH, EAST or WEST."));
			} else {
				neighborSide = switch (nSide) {
				case "N" -> "NORTH";
				case "S" -> "SOUTH";
				case "E" -> "EAST";
				case "W" -> "WEST";
				default -> nSide;
				};
			}
		}

		String rawScale = str(params, "scale");
		if ((rawScale == null || rawScale.isBlank()) && neighborSheet != null) {
			rawScale = neighborSheet.str("scale");
		}
		Scale scale = CartoSchema.parseScale(rawScale, violations, "scale");

		String rawUnit = str(params, "unit");
		if ((rawUnit == null || rawUnit.isBlank()) && neighborSheet != null) {
			rawUnit = neighborSheet.str("unit");
		}
		Unit unit = CartoSchema.parseUnit(rawUnit, scale, violations, "unit");

		ExtentFt extentFt;
		if (params.get("extent") == null && neighborSheet != null && unit != null) {
			ExtentFt nExt = readExtentFt(neighborSheet);
			double halfW = nExt.width() * 0.5;
			double halfH = nExt.height() * 0.5;
			extentFt = new ExtentFt(-halfW, halfW, -halfH, halfH);
		} else {
			extentFt = parseExtent(params.get("extent"), unit == null ? Unit.MILE : unit, violations, "extent");
		}

		String locRef = str(params, "location_ref");
		if (locRef == null || locRef.isBlank()) {
			locRef = str(params, "location");
		}
		Long locationId = null;
		Row locationRow = null;
		Map<String, Object> prelimTitle = parseTitle(params.get("title"), "", new ArrayList<>());
		String prelimTitleText = str(prelimTitle, "text");
		if (locRef == null || locRef.isBlank()) {
			if (neighborSheet != null && violations.isEmpty()) {
				// Auto-materialize a sibling REGION location for this expansion tile so each tile can go LIVE cleanly
				Row neighborLoc = tx.find("location", neighborSheet.lng("location_id")).orElse(null);
				String regName = (prelimTitleText != null && !prelimTitleText.isBlank()) ? prelimTitleText
						: (neighborLoc != null ? neighborLoc.str("name") + " (" + neighborSide + ")"
								: neighborSide + " Region");
				var locCols = new LinkedHashMap<String, Object>();
				locCols.put("campaign_id", cid);
				locCols.put("kind", "REGION");
				locCols.put("parent_id", neighborLoc != null ? neighborLoc.get("parent_id") : null);
				locCols.put("name", regName);
				locCols.put("description",
						"Regional map tile (" + neighborSide + " of " + Ref.of(Ref.SHEET, neighborSheet.id()) + ").");
				locCols.put("materialization", "MATERIALIZED");
				locCols.put("revision", 0L);
				locationId = tx.insert("location", locCols);
				locationRow = tx.get("location", locationId);
			} else {
				violations.add(
						new Violation("location_ref", "REQUIRED", "location_ref is required (e.g. 'location:1')."));
			}
		} else {
			locationRow = loadCampaignLocation(tx, cid, locRef, violations, "location_ref");
			if (locationRow != null) {
				locationId = locationRow.id();
				// If adjacent_to is expanding a tile and the caller passed the same location_ref that already owns
				// the neighbor sheet at this scale, create a child REGION under it so LIVE sheets never collide!
				if (neighborSheet != null && scale != null
						&& Objects.equals(locationId, neighborSheet.lng("location_id"))) {
					String regName = (prelimTitleText != null && !prelimTitleText.isBlank()) ? prelimTitleText
							: locationRow.str("name") + " (" + neighborSide + ")";
					var locCols = new LinkedHashMap<String, Object>();
					locCols.put("campaign_id", cid);
					locCols.put("kind", "REGION");
					locCols.put("parent_id",
							"REGION".equals(locationRow.str("kind")) ? locationId : locationRow.get("parent_id"));
					locCols.put("name", regName);
					locCols.put("description", "Regional map tile (" + neighborSide + " of "
							+ Ref.of(Ref.SHEET, neighborSheet.id()) + ").");
					locCols.put("materialization", "MATERIALIZED");
					locCols.put("revision", 0L);
					locationId = tx.insert("location", locCols);
					locationRow = tx.get("location", locationId);
				}
			}
		}

		Long originLocId = null;
		String originName = "";
		String originRaw = str(params, "origin");
		if (originRaw == null || originRaw.isBlank()) {
			if (locationRow != null) {
				originLocId = locationRow.id();
				originName = locationRow.str("name");
			}
		} else if (originRaw.startsWith(Ref.LOCATION + ":")) {
			Row oRow = loadCampaignLocation(tx, cid, originRaw, violations, "origin");
			if (oRow != null) {
				originLocId = oRow.id();
				originName = oRow.str("name");
			}
		} else {
			originName = originRaw.trim();
		}

		Map<String, Object> titleMap = parseTitle(params.get("title"),
				locationRow != null ? locationRow.str("name") : "", violations);
		String compass = CartoSchema.validatePosition(params.get("compass"), "AUTO", false, violations, "compass");
		String scaleBar = CartoSchema.validatePosition(params.get("scale_bar"), "IN_TITLE", true, violations,
				"scale_bar");
		Map<String, Object> styleMap = parseStyle(params.get("style"), violations);

		double[] computedWorldOffsetFt = null;
		double[] neighborOffsetFt = null;
		if (params.get("world_offset") instanceof List<?> wo && wo.size() == 2 && wo.get(0) instanceof Number wx
				&& wo.get(1) instanceof Number wy && unit != null) {
			computedWorldOffsetFt = new double[] {unit.toFeet(wx.doubleValue()), unit.toFeet(wy.doubleValue())};
			styleMap.put("world_offset_ft", List.of(computedWorldOffsetFt[0], computedWorldOffsetFt[1]));
		} else if (neighborSheet != null && neighborSide != null && extentFt != null) {
			List<Row> allCountry = tx.query(
					"SELECT * FROM world_sheet WHERE campaign_id = ? AND scale IN ('COUNTRY','LOCAL') ORDER BY id",
					cid);
			for (WorldTileOverview.TilePlacement tp : WorldTileOverview.resolveTilePlacements(tx, cid, allCountry)) {
				if (tp.sheet().id() == neighborSheet.id()) {
					neighborOffsetFt = new double[] {tp.offsetXFt(), tp.offsetYFt()};
					break;
				}
			}
			if (neighborOffsetFt == null) {
				neighborOffsetFt = WorldTileOverview.readExplicitOffsetFt(neighborSheet);
			}
			computedWorldOffsetFt = WorldTileOverview.computeAdjacentOffsetFt(tx, cid, neighborSheet, neighborSide,
					extentFt);
			styleMap.put("world_offset_ft", List.of(computedWorldOffsetFt[0], computedWorldOffsetFt[1]));
			var adjMeta = new LinkedHashMap<String, Object>();
			adjMeta.put("sheet", Ref.of(Ref.SHEET, neighborSheet.id()));
			adjMeta.put("side", neighborSide);
			styleMap.put("adjacent_to", adjMeta);
		}

		String status = str(params, "status");
		if (status == null || status.isBlank()) {
			status = "DRAFT";
		} else {
			status = status.trim().toUpperCase(Locale.ROOT);
			if (!CartoSchema.SHEET_STATUSES.contains(status)) {
				violations.add(
						new Violation("status", "INVALID_ENUM", "status must be DRAFT or LIVE; got '" + status + "'."));
			}
		}

		Double originLat = optDouble(params, "origin_latitude", violations, "origin_latitude");
		Double originLon = optDouble(params, "origin_longitude", violations, "origin_longitude");
		Double radiusM = optDouble(params, "world_radius_m", violations, "world_radius_m");
		if (radiusM == null && neighborSheet != null && !neighborSheet.isNull("world_radius_m")) {
			radiusM = ((Number) neighborSheet.get("world_radius_m")).doubleValue();
		}
		if (originLat == null && originLon == null && neighborSheet != null && computedWorldOffsetFt != null
				&& neighborOffsetFt != null) {
			double[] derivedLl = WorldTileOverview.deriveLatLon(neighborSheet,
					computedWorldOffsetFt[0] - neighborOffsetFt[0], computedWorldOffsetFt[1] - neighborOffsetFt[1]);
			if (derivedLl != null) {
				originLat = derivedLl[0];
				originLon = derivedLl[1];
			}
		}
		if (originLat != null && Math.abs(originLat) >= 85.0) {
			violations.add(new Violation("origin_latitude", "OUT_OF_RANGE",
					"origin_latitude must be strictly between -85 and +85 degrees."));
		}
		if (originLon != null && Math.abs(originLon) > 180.0) {
			violations.add(new Violation("origin_longitude", "OUT_OF_RANGE",
					"origin_longitude must be between -180 and +180 degrees."));
		}
		if (radiusM != null && radiusM <= 0.0) {
			violations.add(new Violation("world_radius_m", "OUT_OF_RANGE", "world_radius_m must be positive."));
		}
		Map<String, Object> climateMap = optMap(params, "climate");

		if (!violations.isEmpty()) {
			throw RpgException.validation(violations);
		}
		if ("LIVE".equals(status)) {
			ensureNoOtherLiveSheet(tx, cid, locationId, scale.name(), -1L);
		}

		var cols = new LinkedHashMap<String, Object>();
		cols.put("campaign_id", cid);
		cols.put("location_id", locationId);
		cols.put("scale", scale.name());
		cols.put("unit", unit.name());
		cols.put("origin_location_id", originLocId);
		cols.put("origin_name", originName);
		cols.put("extent_ft_json", Json.write(extentFt.toFeetMap()));
		cols.put("title_json", Json.write(titleMap));
		cols.put("compass", compass);
		cols.put("scale_bar", scaleBar);
		cols.put("style_json", Json.write(styleMap));
		cols.put("origin_latitude", originLat);
		cols.put("origin_longitude", originLon);
		cols.put("world_radius_m", radiusM == null ? 6_371_000.0 : radiusM);
		cols.put("climate_json", Json.write(climateMap == null ? Collections.emptyMap() : climateMap));
		cols.put("source_ref", str(params, "source_ref"));
		cols.put("status", status);
		cols.put("revision", 1L);

		long sheetId = tx.insert("world_sheet", cols);
		Row created = tx.get("world_sheet", sheetId);
		tx.touched(Ref.of(Ref.SHEET, sheetId), 1L);
		var ack = new LinkedHashMap<>(sheetAck(created, campaign, true));
		if (neighborSheet != null && neighborSide != null && computedWorldOffsetFt != null
				&& neighborOffsetFt != null) {
			List<Map<String, Object>> handoffs = WorldTileOverview.computeEdgeHandoffs(tx, neighborSheet, neighborSide,
					neighborOffsetFt, computedWorldOffsetFt, unit);
			if (!handoffs.isEmpty()) {
				ack.put("edge_handoffs", handoffs);
			}
		}
		return enforceMutationBudget(ack);
	}

	private Map<String, Object> updateSheetInTx(
		Tx tx, Row campaign, String sheetRef, Long expectedRev, Map<String, Object> params) {
		long cid = campaign.id();
		Row sheet = requireSheet(tx, cid, sheetRef);
		Harness.requireRevision(sheet, sheetRef, expectedRev);

		var violations = new ArrayList<Violation>();
		var updates = new LinkedHashMap<String, Object>();

		Scale scale = Scale.valueOf(sheet.str("scale"));
		Unit unit = Unit.valueOf(sheet.str("unit"));

		if (params.containsKey("scale") && params.get("scale") != null) {
			Scale nextScale = CartoSchema.parseScale(str(params, "scale"), violations, "scale");
			if (nextScale != null) {
				scale = nextScale;
				updates.put("scale", scale.name());
			}
		}
		if (params.containsKey("unit") && params.get("unit") != null) {
			Unit nextUnit = CartoSchema.parseUnit(str(params, "unit"), scale, violations, "unit");
			if (nextUnit != null) {
				unit = nextUnit;
				updates.put("unit", unit.name());
			}
		}
		if (params.containsKey("origin") && params.get("origin") != null) {
			String originRaw = str(params, "origin");
			if (originRaw != null && originRaw.startsWith(Ref.LOCATION + ":")) {
				Row oRow = loadCampaignLocation(tx, cid, originRaw, violations, "origin");
				if (oRow != null) {
					updates.put("origin_location_id", oRow.id());
					updates.put("origin_name", oRow.str("name"));
				}
			} else if (originRaw != null) {
				updates.put("origin_location_id", null);
				updates.put("origin_name", originRaw.trim());
			}
		}
		if (params.containsKey("extent") && params.get("extent") != null) {
			ExtentFt extentFt = parseExtent(params.get("extent"), unit, violations, "extent");
			if (extentFt != null) {
				updates.put("extent_ft_json", Json.write(extentFt.toFeetMap()));
			}
		}
		if (params.containsKey("title") && params.get("title") != null) {
			Map<String, Object> curTitle = sheet.map("title_json");
			String defaultText = str(curTitle, "text");
			Map<String, Object> nextTitle = parseTitle(params.get("title"), defaultText == null ? "" : defaultText,
					violations);
			updates.put("title_json", Json.write(nextTitle));
		}
		if (params.containsKey("compass") && params.get("compass") != null) {
			updates.put("compass",
					CartoSchema.validatePosition(params.get("compass"), "AUTO", false, violations, "compass"));
		}
		if (params.containsKey("scale_bar") && params.get("scale_bar") != null) {
			updates.put("scale_bar",
					CartoSchema.validatePosition(params.get("scale_bar"), "IN_TITLE", true, violations, "scale_bar"));
		}
		if (params.containsKey("style") && params.get("style") != null) {
			updates.put("style_json", Json.write(parseStyle(params.get("style"), violations)));
		}
		if (params.containsKey("origin_latitude")) {
			Double lat = optDouble(params, "origin_latitude", violations, "origin_latitude");
			if (lat != null && Math.abs(lat) >= 85.0) {
				violations.add(new Violation("origin_latitude", "OUT_OF_RANGE",
						"origin_latitude must be strictly between -85 and +85 degrees."));
			}
			updates.put("origin_latitude", lat);
		}
		if (params.containsKey("origin_longitude")) {
			Double lon = optDouble(params, "origin_longitude", violations, "origin_longitude");
			if (lon != null && Math.abs(lon) > 180.0) {
				violations.add(new Violation("origin_longitude", "OUT_OF_RANGE",
						"origin_longitude must be between -180 and +180 degrees."));
			}
			updates.put("origin_longitude", lon);
		}
		if (params.containsKey("world_radius_m") && params.get("world_radius_m") != null) {
			Double r = optDouble(params, "world_radius_m", violations, "world_radius_m");
			if (r != null && r <= 0.0) {
				violations.add(new Violation("world_radius_m", "OUT_OF_RANGE", "world_radius_m must be positive."));
			}
			if (r != null) {
				updates.put("world_radius_m", r);
			}
		}
		if (params.containsKey("climate") && params.get("climate") != null) {
			Map<String, Object> cMap = optMap(params, "climate");
			if (cMap != null) {
				updates.put("climate_json", Json.write(cMap));
			}
		}
		String nextStatus = sheet.str("status");
		if (params.containsKey("status") && params.get("status") != null) {
			nextStatus = str(params, "status").trim().toUpperCase(Locale.ROOT);
			if (!CartoSchema.SHEET_STATUSES.contains(nextStatus)) {
				violations.add(new Violation("status", "INVALID_ENUM",
						"status must be DRAFT or LIVE; got '" + nextStatus + "'."));
			}
			updates.put("status", nextStatus);
		}

		if (!violations.isEmpty()) {
			throw RpgException.validation(violations);
		}
		if ("LIVE".equals(nextStatus)) {
			ensureNoOtherLiveSheet(tx, cid, sheet.lng("location_id"), scale.name(), sheet.id());
		}

		long nextRev = sheet.lng("revision") + 1L;
		updates.put("revision", nextRev);
		tx.update("world_sheet", sheet.id(), updates);
		Row updated = tx.get("world_sheet", sheet.id());
		tx.touched(sheetRef, nextRev);
		return sheetAck(updated, campaign, false);
	}

	// =========================================================================
	// PUT (all-or-nothing batch upsert by key)
	// =========================================================================

	public Map<String, Object> put(String operationId, String campaignRef, Map<String, Object> params) {
		long cid = Ref.id(campaignRef, Ref.CAMPAIGN);
		Map<String, Object> safe = params == null ? Collections.emptyMap() : params;
		enforcePutSizeBudgets(safe);
		boolean dryRun = Boolean.TRUE.equals(optBool(safe, "dry_run"));
		if (dryRun) {
			return db.read(tx -> {
				Row campaign = Harness.campaign(tx, campaignRef);
				return putInTx(tx, campaign, safe, true);
			});
		}
		var mutation = Database.Mutation.of("world_map_put", cid, operationId, "GM", safe);
		return db.mutate(mutation, tx -> {
			Row campaign = Harness.requireMutation(tx, campaignRef, "world_map_put");
			return putInTx(tx, campaign, safe, false);
		});
	}

	private static void enforcePutSizeBudgets(Map<String, Object> params) {
		int jsonChars = Json.write(params).length();
		if (jsonChars > CartoSchema.MAX_PUT_CHARS) {
			throw RpgException.validation(List
					.of(new Violation("params", "SIZE_LIMIT", "PUT params are " + jsonChars + " characters (maximum "
							+ CartoSchema.MAX_PUT_CHARS + "). Split the call into smaller batches.")));
		}
		Object elemsObj = params.get("elements");
		if (elemsObj instanceof List<?> list && list.size() > CartoSchema.MAX_PUT_ELEMENTS) {
			throw RpgException.validation(List.of(new Violation("elements", "SIZE_LIMIT", "PUT contains " + list.size()
					+ " elements (maximum " + CartoSchema.MAX_PUT_ELEMENTS + "). Split the call.")));
		}
	}

	Map<String, Object> putInTx(Tx tx, Row campaign, Map<String, Object> params, boolean dryRun) {
		long cid = campaign.id();
		String sheetRef = str(params, "sheet");
		if (sheetRef == null || sheetRef.isBlank()) {
			throw RpgException.validation(List.of(new Violation("sheet", "REQUIRED", "sheet is required (sheet:N).")));
		}
		Row sheet = requireSheet(tx, cid, sheetRef);
		Harness.requireRevision(sheet, sheetRef, optLong(params, "expected_revision"));

		List<Map<String, Object>> elements = reqMapList(params, "elements");
		if (elements.isEmpty()) {
			throw RpgException.validation(
					List.of(new Violation("elements", "REQUIRED", "elements must contain at least one element.")));
		}

		Unit unit = Unit.valueOf(sheet.str("unit"));
		ExtentFt extentFt = readExtentFt(sheet);

		// Existing elements on the sheet for cross-validation (e.g. via/passes place keys)
		Map<String, Row> existingByKey = new LinkedHashMap<>();
		for (Row r : tx.query("SELECT * FROM world_element WHERE sheet_id = ? ORDER BY id", sheet.id())) {
			existingByKey.put(r.str("element_key"), r);
		}

		// Pre-index batch keys and kinds so a single PUT can add places AND roads referencing them
		Map<String, String> batchKindByKey = new LinkedHashMap<>();
		Set<String> seenBatchKeys = new LinkedHashSet<>();
		var violations = new ArrayList<Violation>();
		for (int i = 0; i < elements.size(); i++) {
			Map<String, Object> el = elements.get(i);
			String key = str(el, "key");
			if (!CartoSchema.isValidKey(key)) {
				violations.add(new Violation("elements[" + i + "].key", "INVALID_KEY",
						"key is required and must be a slug (letters, digits, '-', '_', '.', ':')."));
				continue;
			}
			if (!seenBatchKeys.add(key)) {
				violations.add(new Violation("elements[" + i + "].key", "DUPLICATE_KEY",
						"Duplicate element key '" + key + "' in the same PUT call."));
			}
			String rawKind = str(el, "kind");
			if (rawKind != null) {
				batchKindByKey.put(key, rawKind.trim().toUpperCase(Locale.ROOT));
			} else if (existingByKey.containsKey(key)) {
				batchKindByKey.put(key, existingByKey.get(key).str("kind"));
			}
		}

		List<ValidatedElement> validated = new ArrayList<>(elements.size());
		for (int i = 0; i < elements.size(); i++) {
			ValidatedElement ve = validateElement(tx, cid, sheet, unit, extentFt, existingByKey, batchKindByKey,
					elements, elements.get(i), i, violations);
			if (ve != null) {
				validated.add(ve);
			}
		}

		if (!violations.isEmpty()) {
			throw RpgException.validation(violations);
		}

		int added = 0;
		int changed = 0;
		long nextSheetRev = sheet.lng("revision") + 1L;
		long clockSeq = currentClockSeq(tx, cid);
		int currentDay = (int) (clockSeq / GameTime.MINUTES_PER_DAY + 1L);
		Map<String, Object> derived = new LinkedHashMap<>();

		for (ValidatedElement ve : validated) {
			Row existing = existingByKey.get(ve.key);
			if (existing == null) {
				added++;
			} else {
				changed++;
			}
			if (ve.population != null && ve.kindSpec.kindClass() == CartoSchema.KindClass.PLACE) {
				Map<?, ?> dials = ve.properties.get("dials") instanceof Map<?, ?> dm ? dm : null;
				derived.put(ve.key, PopulationModel.derive(ve.population, ve.kindSpec.name(), dials).toMap());
			}
			if (dryRun) {
				continue;
			}
			long nextElemRev = existing == null ? 1L : existing.lng("revision") + 1L;
			var cols = new LinkedHashMap<String, Object>();
			cols.put("campaign_id", cid);
			cols.put("sheet_id", sheet.id());
			cols.put("element_key", ve.key);
			cols.put("kind", ve.kindSpec.name());
			cols.put("name", ve.name);
			cols.put("short_name", ve.shortName);
			cols.put("geometry_form", ve.geometryForm.name());
			cols.put("geometry_ft_json", Json.write(ve.geometryFt));
			cols.put("location_id", ve.locationId);
			cols.put("connection_id", ve.connectionId);
			cols.put("origin", ve.origin);
			cols.put("sources_json", Json.write(ve.sources));
			cols.put("rank", ve.rank);
			cols.put("visibility", ve.visibility);
			cols.put("population", ve.population);
			cols.put("facts_json", Json.write(ve.facts));
			cols.put("label_json", Json.write(ve.label));
			cols.put("properties_json", Json.write(ve.properties));
			cols.put("status", ve.status);
			cols.put("since_day", ve.sinceDay);
			cols.put("until_day", ve.untilDay);
			cols.put("due_day", ve.dueDay);
			cols.put("due_label", ve.dueLabel);
			cols.put("character_text", ve.characterText);
			cols.put("accept_json", Json.write(ve.accept));
			cols.put("revision", nextElemRev);

			if (existing == null) {
				tx.insert("world_element", cols);
				recordHistoryInTx(tx, cid, sheet.id(), ve.key, "CREATED", ve.status, ve.population, ve.sinceDay,
						ve.untilDay, ve.dueDay, ve.dueLabel, ve.replacesKey, ve.extendsKey, currentDay, clockSeq);
			} else {
				boolean statusChanged = !existing.str("status").equals(ve.status);
				Integer prevPop = existing.integer("population");
				boolean popChanged = (prevPop == null) != (ve.population == null)
						|| (prevPop != null && !prevPop.equals(ve.population));
				if (statusChanged || popChanged) {
					int transitionDay = (ve.explicitSince && ve.sinceDay != null) ? ve.sinceDay
							: ("GONE".equals(ve.status) && ve.explicitUntil && ve.untilDay != null) ? ve.untilDay
									: currentDay;
					Integer effSince = (ve.explicitSince && ve.sinceDay == null) ? null : transitionDay;
					Integer effUntil = ve.explicitUntil ? ve.untilDay : null;
					Integer effDueDay = ve.dueDay;
					String effDueLabel = ve.dueLabel;
					if (statusChanged && !ve.explicitDue && isInProgressStatus(existing.str("status"))
							&& !isInProgressStatus(ve.status)) {
						effDueDay = null;
						effDueLabel = null;
					}
					cols.put("since_day", effSince);
					cols.put("until_day", effUntil);
					cols.put("due_day", effDueDay);
					cols.put("due_label", effDueLabel);
					closeOpenHistoryIntervalInTx(tx, cid, sheet.id(), existing, transitionDay);
					tx.update("world_element", existing.id(), cols);
					String changeKind = statusChanged ? ("GONE".equals(ve.status) ? "GONE" : "STATUS") : "POPULATION";
					recordHistoryInTx(tx, cid, sheet.id(), ve.key, changeKind, ve.status, ve.population, effSince,
							effUntil, effDueDay, effDueLabel, ve.replacesKey, ve.extendsKey, currentDay, clockSeq);
				} else {
					boolean changedContent = hasElementChanges(existing, cols);
					tx.update("world_element", existing.id(), cols);
					if (ve.explicitSince || ve.explicitUntil || ve.explicitDue) {
						syncOpenHistoryDatesInTx(tx, sheet.id(), ve.key, ve.sinceDay, ve.untilDay, ve.dueDay,
								ve.dueLabel);
					}
					if (changedContent) {
						recordHistoryInTx(tx, cid, sheet.id(), ve.key, "UPDATED", ve.status, ve.population, ve.sinceDay,
								ve.untilDay, ve.dueDay, ve.dueLabel, ve.replacesKey, ve.extendsKey, currentDay,
								clockSeq);
					}
				}
			}
		}

		if (!dryRun) {
			tx.update("world_sheet", sheet.id(), singletonMap("revision", nextSheetRev));
			tx.touched(sheetRef, nextSheetRev);
		}

		Row currentSheet = tx.get("world_sheet", sheet.id());
		List<CartoChecker.Finding> allFindings = dryRun ? List.of() : CartoChecker.check(tx, currentSheet);
		// Include findings relevant to the keys touched in this PUT (or all if small)
		Set<String> touchedKeys = new LinkedHashSet<>();
		for (ValidatedElement ve : validated) {
			touchedKeys.add(ve.key);
		}
		List<Map<String, Object>> reportedFindings = new ArrayList<>();
		int remaining = 0;
		for (CartoChecker.Finding f : allFindings) {
			boolean relevant = f.keys().isEmpty() || f.keys().stream().anyMatch(touchedKeys::contains)
					|| f.level() == CartoChecker.Level.WARN;
			if (!relevant) {
				continue;
			}
			if (reportedFindings.size() < CartoSchema.MAX_MUTATION_FINDINGS) {
				reportedFindings.add(f.toMap());
			} else {
				remaining++;
			}
		}

		var out = new LinkedHashMap<String, Object>();
		out.put("sheet", sheetRef);
		out.put("revision", dryRun ? sheet.lng("revision") : nextSheetRev);
		if (dryRun) {
			out.put("dry_run", true);
		}
		out.put("added", added);
		out.put("changed", changed);
		if (!derived.isEmpty()) {
			out.put("derived", derived);
		}
		out.put("findings", reportedFindings);
		if (remaining > 0) {
			out.put("remaining_findings", remaining);
		}
		return enforceMutationBudget(out);
	}

	// =========================================================================
	// REMOVE (correction — deletes element and its history)
	// =========================================================================

	public Map<String, Object> remove(String operationId, String campaignRef, Map<String, Object> params) {
		long cid = Ref.id(campaignRef, Ref.CAMPAIGN);
		Map<String, Object> safe = params == null ? Collections.emptyMap() : params;
		var mutation = Database.Mutation.of("world_map_remove", cid, operationId, "GM", safe);
		return db.mutate(mutation, tx -> {
			Harness.requireMutation(tx, campaignRef, "world_map_remove");
			String sheetRef = str(safe, "sheet");
			if (sheetRef == null || sheetRef.isBlank()) {
				throw RpgException
						.validation(List.of(new Violation("sheet", "REQUIRED", "sheet is required (sheet:N).")));
			}
			Row sheet = requireSheet(tx, cid, sheetRef);
			Harness.requireRevision(sheet, sheetRef, optLong(safe, "expected_revision"));
			List<String> keys = reqStringList(safe, "keys");
			if (keys.isEmpty()) {
				throw RpgException.validation(
						List.of(new Violation("keys", "REQUIRED", "keys must contain at least one element key.")));
			}

			List<String> removed = new ArrayList<>();
			List<String> missing = new ArrayList<>();
			for (String key : keys) {
				Optional<Row> el = tx.queryOne("SELECT * FROM world_element WHERE sheet_id = ? AND element_key = ?",
						sheet.id(), key);
				if (el.isEmpty()) {
					missing.add(key);
					continue;
				}
				List<Row> hist = tx.query("SELECT id FROM world_element_history WHERE sheet_id = ? AND element_key = ?",
						sheet.id(), key);
				for (Row h : hist) {
					tx.delete("world_element_history", h.id());
				}
				tx.delete("world_element", el.get().id());
				removed.add(key);
			}
			long nextRev = sheet.lng("revision");
			if (!removed.isEmpty()) {
				nextRev++;
				tx.update("world_sheet", sheet.id(), singletonMap("revision", nextRev));
				tx.touched(sheetRef, nextRev);
			}
			var out = new LinkedHashMap<String, Object>();
			out.put("sheet", sheetRef);
			out.put("revision", nextRev);
			out.put("removed", removed.size());
			out.put("removed_keys", removed);
			if (!missing.isEmpty()) {
				out.put("not_found", missing);
			}
			return enforceMutationBudget(out);
		});
	}

	// =========================================================================
	// GET (paged read in sheet.unit, <= 8,000 chars per page)
	// =========================================================================

	public Map<String, Object> get(String campaignRef, Map<String, Object> params) {
		long cid = Ref.id(campaignRef, Ref.CAMPAIGN);
		Map<String, Object> safe = params == null ? Collections.emptyMap() : params;
		return db.read(tx -> {
			Harness.campaign(tx, campaignRef);
			String sheetRef = str(safe, "sheet");
			if (sheetRef == null || sheetRef.isBlank()) {
				// Without sheet, return compact list of campaign sheets
				return listSheets(tx, cid);
			}
			Row sheet = requireSheet(tx, cid, sheetRef);
			Unit unit = Unit.valueOf(sheet.str("unit"));

			List<String> filterKeys = optStringList(safe, "keys");
			String filterKind = str(safe, "kind");
			if (filterKind != null) {
				filterKind = filterKind.trim().toUpperCase(Locale.ROOT);
			}
			ExtentFt windowFt = null;
			if (safe.get("window") != null) {
				var v = new ArrayList<Violation>();
				windowFt = parseExtent(safe.get("window"), unit, v, "window");
				if (!v.isEmpty()) {
					throw RpgException.validation(v);
				}
			}
			Integer changedSinceDay = null;
			if (safe.containsKey("changed_since") && safe.get("changed_since") != null) {
				var v = new ArrayList<Violation>();
				changedSinceDay = parseDay(safe.get("changed_since"), v, "changed_since");
				if (!v.isEmpty()) {
					throw RpgException.validation(v);
				}
			}

			int offset = parseCursor(str(safe, "cursor"));
			List<Row> rows = tx.query("SELECT * FROM world_element WHERE sheet_id = ? ORDER BY id", sheet.id());
			Set<String> keySet = filterKeys == null ? null : new LinkedHashSet<>(filterKeys);

			Map<String, List<Row>> recentHistoryByKey = null;
			if (changedSinceDay != null) {
				recentHistoryByKey = new LinkedHashMap<>();
				for (Row h : tx.query(
						"SELECT * FROM world_element_history WHERE sheet_id = ? "
								+ "AND (recorded_day >= ? OR (since_day IS NOT NULL AND since_day >= ?)) ORDER BY id",
						sheet.id(), changedSinceDay, changedSinceDay)) {
					recentHistoryByKey.computeIfAbsent(h.str("element_key"), k -> new ArrayList<>()).add(h);
				}
			}

			List<Map<String, Object>> matching = new ArrayList<>();
			for (Row row : rows) {
				String elKey = row.str("element_key");
				if (keySet != null && !keySet.contains(elKey)) {
					continue;
				}
				if (filterKind != null && !filterKind.equals(row.str("kind"))) {
					continue;
				}
				if (windowFt != null && !elementIntersectsWindow(row, windowFt)) {
					continue;
				}
				List<Row> elHist = recentHistoryByKey == null ? null : recentHistoryByKey.get(elKey);
				if (changedSinceDay != null) {
					Integer rowSince = row.integer("since_day");
					boolean matchedBySince = rowSince != null && rowSince >= changedSinceDay;
					if ((elHist == null || elHist.isEmpty()) && !matchedBySince) {
						continue;
					}
				}
				Map<String, Object> pub = elementRowToPublicMap(row, unit);
				if (changedSinceDay != null && elHist != null && !elHist.isEmpty()) {
					var changeList = new ArrayList<Map<String, Object>>(elHist.size());
					for (Row h : elHist) {
						var cm = new LinkedHashMap<String, Object>();
						cm.put("change_kind", h.str("change_kind"));
						cm.put("status", h.str("status"));
						if (!h.isNull("population")) {
							cm.put("population", h.intOr("population", 0));
						}
						if (!h.isNull("since_day")) {
							cm.put("since", "Day " + h.intOr("since_day", 1));
						}
						if (!h.isNull("until_day")) {
							cm.put("until", "Day " + h.intOr("until_day", 1));
						}
						cm.put("recorded_day", "Day " + h.intOr("recorded_day", 1));
						if (h.str("replaces_key") != null && !h.str("replaces_key").isBlank()) {
							cm.put("replaces", h.str("replaces_key"));
						}
						if (h.str("extends_key") != null && !h.str("extends_key").isBlank()) {
							cm.put("extends", h.str("extends_key"));
						}
						changeList.add(cm);
					}
					pub.put("changes", changeList);
				}
				matching.add(pub);
			}

			var page = new ArrayList<Map<String, Object>>();
			var header = new LinkedHashMap<String, Object>();
			header.put("sheet", sheetSummary(sheet));
			if (changedSinceDay != null) {
				header.put("changed_since", "Day " + changedSinceDay);
			}
			header.put("total_elements", matching.size());
			header.put("elements", page);

			int baseSize = Json.write(header).length() + 64;
			int used = baseSize;
			int nextIdx = offset;
			for (int i = offset; i < matching.size(); i++) {
				Map<String, Object> item = matching.get(i);
				int itemSize = Json.write(item).length() + 1;
				if (!page.isEmpty() && used + itemSize > CartoSchema.MAX_READ_PAGE_CHARS) {
					break;
				}
				page.add(item);
				used += itemSize;
				nextIdx = i + 1;
			}

			var out = new LinkedHashMap<String, Object>();
			out.put("sheet", sheetSummary(sheet));
			if (changedSinceDay != null) {
				out.put("changed_since", "Day " + changedSinceDay);
			}
			out.put("total_elements", matching.size());
			out.put("elements", page);
			if (nextIdx < matching.size()) {
				out.put("next_cursor", Integer.toString(nextIdx));
			}
			return out;
		});
	}

	// =========================================================================
	// FACTS (what is established about a location before drawing, <= 8,000 chars)
	// =========================================================================

	public Map<String, Object> facts(String campaignRef, Map<String, Object> params) {
		long cid = Ref.id(campaignRef, Ref.CAMPAIGN);
		Map<String, Object> safe = params == null ? Collections.emptyMap() : params;
		return db.read(tx -> {
			Harness.campaign(tx, campaignRef);
			String locRef = str(safe, "location");
			if (locRef == null || locRef.isBlank()) {
				throw RpgException.validation(
						List.of(new Violation("location", "REQUIRED", "location is required (location:N).")));
			}
			long rootId = Ref.id(locRef, Ref.LOCATION);
			Row root = tx.find("location", rootId).orElseThrow(() -> RpgException.notFound("Location " + locRef));
			if (root.lng("campaign_id") != cid) {
				throw RpgException.invalidArgument(locRef + " belongs to another campaign.");
			}

			String section = str(safe, "section");
			String secNorm = section == null || section.isBlank() ? "ALL" : section.trim().toUpperCase(Locale.ROOT);
			int cursor = parseCursor(str(safe, "cursor"));

			List<Row> descendants = CartoChecker.collectDescendants(tx, cid, rootId);
			Set<Long> treeIds = new LinkedHashSet<>();
			Map<Long, Row> locById = new LinkedHashMap<>();
			for (Row l : descendants) {
				treeIds.add(l.id());
				locById.put(l.id(), l);
			}
			for (Row all : tx.query("SELECT * FROM location WHERE campaign_id = ? ORDER BY id", cid)) {
				locById.putIfAbsent(all.id(), all);
			}

			// 1. Location details & children
			var locSummary = new LinkedHashMap<String, Object>();
			locSummary.put("ref", Ref.of(Ref.LOCATION, root.id()));
			locSummary.put("name", root.str("name"));
			locSummary.put("kind", root.str("kind"));
			if (root.str("description") != null) {
				locSummary.put("description", root.str("description"));
			}
			locSummary.put("features", root.isNull("features_json") ? List.of() : root.list("features_json"));

			var children = new ArrayList<Map<String, Object>>();
			for (Row l : descendants) {
				if (l.id() == rootId) {
					continue;
				}
				var cm = new LinkedHashMap<String, Object>();
				cm.put("ref", Ref.of(Ref.LOCATION, l.id()));
				cm.put("name", l.str("name"));
				cm.put("kind", l.str("kind"));
				cm.put("parent", Ref.ofNullable(Ref.LOCATION, l.lng("parent_id")));
				children.add(cm);
			}

			// 2. Connections touching this location or any descendant
			var connections = new ArrayList<Map<String, Object>>();
			for (Row c : tx.query("SELECT * FROM location_connection WHERE campaign_id = ? ORDER BY id", cid)) {
				long a = c.lng("location_a_id");
				long b = c.lng("location_b_id");
				if (!treeIds.contains(a) && !treeIds.contains(b)) {
					continue;
				}
				Map<String, Object> dist = c.map("distance_json");
				var cm = new LinkedHashMap<String, Object>();
				cm.put("connection_ref", Ref.of(Ref.CONNECTION, c.id()));
				cm.put("from", Ref.of(Ref.LOCATION, a));
				cm.put("from_name", locById.containsKey(a) ? locById.get(a).str("name") : "");
				cm.put("to", Ref.of(Ref.LOCATION, b));
				cm.put("to_name", locById.containsKey(b) ? locById.get(b).str("name") : "");
				cm.put("kind", c.str("kind"));
				if (dist.get("distance_miles") != null) {
					cm.put("miles", dist.get("distance_miles"));
				}
				if (dist.get("travel_minutes") != null) {
					cm.put("minutes", dist.get("travel_minutes"));
				}
				connections.add(cm);
			}

			// 3. Fixed building/room dimensions from saved tactical maps (map_scene)
			var fixedSizes = new ArrayList<Map<String, Object>>();
			for (Row sc : tx.query(
					"SELECT * FROM map_scene WHERE campaign_id = ? AND kind IN ('DUNGEON','SCENE','SETTLEMENT') ORDER BY id",
					cid)) {
				Long scLocId = sc.lng("location_id");
				boolean matches = scLocId != null && treeIds.contains(scLocId);
				Map<String, Object> doc = sc.map("document_json");
				List<Map<String, Object>> matchingRooms = new ArrayList<>();
				if (doc.get("rooms") instanceof List<?> rooms) {
					for (Object ro : rooms) {
						if (!(ro instanceof Map<?, ?> rm)) {
							continue;
						}
						boolean roomMatches = matches;
						if (rm.get("location_ref") instanceof String rref && rref.startsWith(Ref.LOCATION + ":")) {
							try {
								if (treeIds.contains(Ref.id(rref, Ref.LOCATION))) {
									roomMatches = true;
								}
							} catch (RuntimeException ignored) {
							}
						}
						if (!roomMatches) {
							continue;
						}
						double[] dims = measureRoomFeet(rm);
						if (dims != null) {
							var rOut = new LinkedHashMap<String, Object>();
							rOut.put("source", Ref.of(Ref.MAP, sc.id()));
							rOut.put("map_name", sc.str("name"));
							rOut.put("name", rm.get("name") != null ? rm.get("name") : rm.get("key"));
							if (rm.get("location_ref") != null) {
								rOut.put("location_ref", rm.get("location_ref"));
							}
							rOut.put("width_ft", CartoGeometry.roundUnit(dims[0]));
							rOut.put("height_ft", CartoGeometry.roundUnit(dims[1]));
							matchingRooms.add(rOut);
						}
					}
				}
				if (matches && matchingRooms.isEmpty()) {
					double[] bounds = measureBoundsFeet(doc);
					if (bounds != null) {
						var bOut = new LinkedHashMap<String, Object>();
						bOut.put("source", Ref.of(Ref.MAP, sc.id()));
						bOut.put("name", sc.str("name"));
						bOut.put("location_ref", Ref.of(Ref.LOCATION, scLocId));
						bOut.put("width_ft", CartoGeometry.roundUnit(bounds[0]));
						bOut.put("height_ft", CartoGeometry.roundUnit(bounds[1]));
						fixedSizes.add(bOut);
					}
				} else {
					fixedSizes.addAll(matchingRooms);
				}
			}

			// 4. Location facts (including recorded population)
			var locFacts = new ArrayList<Map<String, Object>>();
			Set<Long> hasPopulation = new LinkedHashSet<>();
			for (Row lf : tx.query("SELECT * FROM location_fact WHERE campaign_id = ? ORDER BY id", cid)) {
				long lid = lf.lng("location_id");
				if (!treeIds.contains(lid)) {
					continue;
				}
				var fm = new LinkedHashMap<String, Object>();
				fm.put("location", Ref.of(Ref.LOCATION, lid));
				fm.put("location_name", locById.containsKey(lid) ? locById.get(lid).str("name") : "");
				fm.put("type", lf.str("fact_type"));
				if (!lf.str("target_ref").isBlank()) {
					fm.put("target", lf.str("target_ref"));
				}
				Map<String, Object> fj = lf.map("fact_json");
				if (!fj.isEmpty()) {
					fm.put("details", fj);
				}
				fm.put("origin", lf.str("origin"));
				if (lf.intOr("since_day", 0) > 0) {
					fm.put("since", "Day " + lf.intOr("since_day", 0));
				}
				if ("POPULATION".equalsIgnoreCase(lf.str("fact_type"))) {
					hasPopulation.add(lid);
				}
				locFacts.add(fm);
			}

			// 5. Existing vector sheets + planned/in-progress work + unconverted legacy regions/drafts
			var sheets = new ArrayList<Map<String, Object>>();
			var plannedWork = new ArrayList<Map<String, Object>>();
			int currentDay = (int) (currentClockSeq(tx, cid) / GameTime.MINUTES_PER_DAY + 1L);
			Set<Long> placedOnSheets = new LinkedHashSet<>();
			Set<String> convertedSources = new LinkedHashSet<>();
			for (Row sh : tx.query("SELECT * FROM world_sheet WHERE campaign_id = ? ORDER BY id", cid)) {
				if (sh.str("source_ref") != null) {
					convertedSources.add(sh.str("source_ref"));
				}
				if (treeIds.contains(sh.lng("location_id"))) {
					sheets.add(sheetSummary(sh));
					for (Row el : tx.query(
							"SELECT element_key, name, kind, location_id, population, status, since_day, due_day, due_label "
									+ "FROM world_element WHERE sheet_id = ? ORDER BY id",
							sh.id())) {
						if (!el.isNull("location_id")) {
							placedOnSheets.add(el.lng("location_id"));
							if (!el.isNull("population")) {
								hasPopulation.add(el.lng("location_id"));
							}
						}
						String st = el.str("status");
						if (isInProgressStatus(st)) {
							var pw = new LinkedHashMap<String, Object>();
							pw.put("sheet", Ref.of(Ref.SHEET, sh.id()));
							pw.put("key", el.str("element_key"));
							if (!el.str("name").isBlank()) {
								pw.put("name", el.str("name"));
							}
							pw.put("kind", el.str("kind"));
							pw.put("status", st);
							if (!el.isNull("since_day")) {
								pw.put("since", "Day " + el.intOr("since_day", 1));
							}
							if (!el.isNull("due_day")) {
								int dd = el.intOr("due_day", 1);
								pw.put("due", "Day " + dd);
								if (currentDay > dd) {
									pw.put("overdue", true);
								}
							} else if (el.str("due_label") != null && !el.str("due_label").isBlank()) {
								pw.put("due", el.str("due_label"));
							}
							if (el.str("due_label") != null && !el.str("due_label").isBlank()) {
								pw.put("due_label", el.str("due_label"));
							}
							plannedWork.add(pw);
						}
					}
				}
			}
			var legacyRegions = new ArrayList<Map<String, Object>>();
			for (Row lm : tx.query("SELECT * FROM map_scene WHERE campaign_id = ? AND kind = 'REGION' ORDER BY id",
					cid)) {
				String ref = Ref.of(Ref.MAP, lm.id());
				if (!convertedSources.contains(ref)) {
					var m = new LinkedHashMap<String, Object>();
					m.put("ref", ref);
					m.put("kind", "PUBLISHED_REGION");
					m.put("name", lm.str("name"));
					legacyRegions.add(m);
				}
			}
			for (Row lp : tx.query(
					"SELECT * FROM map_preparation WHERE campaign_id = ? AND kind = 'REGION' AND status <> 'PUBLISHED' ORDER BY id",
					cid)) {
				String ref = Ref.of(Ref.PREPARATION, lp.id());
				if (!convertedSources.contains(ref)) {
					var m = new LinkedHashMap<String, Object>();
					m.put("ref", ref);
					m.put("kind", "REGION_DRAFT");
					m.put("name", lp.str("name"));
					legacyRegions.add(m);
				}
			}

			// 5b. Parent regional sheet context (if this settlement/site was placed as an element on a COUNTRY/LOCAL sheet)
			Map<String, Object> parentWorldContext = !"REGION".equals(root.str("kind"))
					? WorldTileOverview.extractParentWorldContext(tx, cid, rootId) : null;
			if (parentWorldContext != null) {
				placedOnSheets.add(rootId);
				if (parentWorldContext.get("population") != null) {
					hasPopulation.add(rootId);
				}
			}

			// 6. Gaps (unplaced locations, settlements lacking population, unmapped fact targets)
			var gaps = new ArrayList<String>();
			for (Row l : descendants) {
				if (l.id() != rootId && !placedOnSheets.contains(l.id())
						&& List.of("REGION", "SETTLEMENT", "SITE").contains(l.str("kind"))) {
					gaps.add("Unplaced location: " + l.str("name") + " (" + Ref.of(Ref.LOCATION, l.id()) + ")");
				}
				if ("SETTLEMENT".equals(l.str("kind")) && !hasPopulation.contains(l.id())) {
					gaps.add("Missing population: " + l.str("name") + " (" + Ref.of(Ref.LOCATION, l.id()) + ")");
				}
			}
			for (Map<String, Object> fm : locFacts) {
				Object tgt = fm.get("target");
				if (tgt instanceof String t && t.startsWith(Ref.LOCATION + ":")) {
					try {
						long tid = Ref.id(t, Ref.LOCATION);
						if (!placedOnSheets.contains(tid)) {
							gaps.add("Fact target not yet placed on any sheet: " + t + " (referenced by "
									+ fm.get("location") + ")");
						}
					} catch (RuntimeException ignored) {
					}
				}
			}

			// Assemble paged reply strictly <= 8,000 chars
			var out = new LinkedHashMap<String, Object>();
			out.put("location", locSummary);
			out.put("chronicle_note",
					"Positions spoken in play are in the chronicle; search it with chronicle:FIND for 'north of', 'south of', 'gate', 'river', 'road'.");

			if ("ALL".equals(secNorm)) {
				if (parentWorldContext != null) {
					out.put("parent_world_context", parentWorldContext);
				}
				packFactsSection(out, "children", children, 2000);
				packFactsSection(out, "connections", connections, 2000);
				packFactsSection(out, "fixed_sizes", fixedSizes, 1400);
				packFactsSection(out, "location_facts", locFacts, 1200);
				if (!sheets.isEmpty()) {
					out.put("sheets", sheets);
				}
				if (!plannedWork.isEmpty()) {
					packFactsSection(out, "planned_work", plannedWork, 900);
				}
				if (!legacyRegions.isEmpty()) {
					out.put("legacy_regions", legacyRegions);
				}
				packFactsSection(out, "gaps", gaps, 900);
			} else {
				List<?> items = switch (secNorm) {
				case "LOCATIONS", "CHILDREN" -> children;
				case "CONNECTIONS" -> connections;
				case "FIXED_SIZES" -> fixedSizes;
				case "FACTS", "LOCATION_FACTS" -> locFacts;
				case "SHEETS" -> sheets;
				case "PLANNED_WORK", "WORK" -> plannedWork;
				case "LEGACY" -> legacyRegions;
				case "GAPS" -> gaps;
				default -> throw RpgException.invalidArgument("Unknown section '" + section
						+ "'; use ALL, LOCATIONS, CONNECTIONS, FIXED_SIZES, FACTS, SHEETS, PLANNED_WORK, LEGACY or GAPS.");
				};
				out.put("section", secNorm);
				paginateInto(out, "items", items, cursor, CartoSchema.MAX_READ_PAGE_CHARS);
			}
			return trimFactsToBudget(out);
		});
	}

	// =========================================================================
	// CHECK (findings sorted WARN -> NOTE, paged <= 8,000 chars)
	// =========================================================================

	public Map<String, Object> check(String campaignRef, Map<String, Object> params) {
		long cid = Ref.id(campaignRef, Ref.CAMPAIGN);
		Map<String, Object> safe = params == null ? Collections.emptyMap() : params;
		return db.read(tx -> {
			Harness.campaign(tx, campaignRef);
			String sheetRef = str(safe, "sheet");
			if (sheetRef == null || sheetRef.isBlank()) {
				throw RpgException
						.validation(List.of(new Violation("sheet", "REQUIRED", "sheet is required (sheet:N).")));
			}
			Row sheet = requireSheet(tx, cid, sheetRef);
			List<String> filterKeys = optStringList(safe, "keys");
			Set<String> keySet = filterKeys == null ? null : new LinkedHashSet<>(filterKeys);
			String filterLevel = str(safe, "level");
			if (filterLevel != null) {
				filterLevel = filterLevel.trim().toUpperCase(Locale.ROOT);
			}
			int cursor = parseCursor(str(safe, "cursor"));

			List<CartoChecker.Finding> all = new ArrayList<>(CartoChecker.check(tx, sheet));
			all.addAll(WorldTileOverview.checkTileSeams(tx, sheet, CartoChecker.resolve(tx, sheet)));
			List<Map<String, Object>> matching = new ArrayList<>();
			int warnCount = 0;
			int noteCount = 0;
			for (CartoChecker.Finding f : all) {
				if (filterLevel != null && !filterLevel.equals(f.level().name())) {
					continue;
				}
				if (keySet != null && f.keys().stream().noneMatch(keySet::contains)) {
					continue;
				}
				if (f.level() == CartoChecker.Level.WARN) {
					warnCount++;
				} else {
					noteCount++;
				}
				matching.add(f.toMap());
			}

			var out = new LinkedHashMap<String, Object>();
			out.put("sheet", sheetRef);
			out.put("revision", sheet.lng("revision"));
			out.put("warn_count", warnCount);
			out.put("note_count", noteCount);
			out.put("total_findings", matching.size());
			paginateInto(out, "findings", matching, cursor, CartoSchema.MAX_READ_PAGE_CHARS);
			return out;
		});
	}

	// =========================================================================
	// DESCRIBE (deterministic spatial prose for text-only agents, <= 8,000 chars)
	// =========================================================================

	public Map<String, Object> describe(String campaignRef, Map<String, Object> params) {
		long cid = Ref.id(campaignRef, Ref.CAMPAIGN);
		Map<String, Object> safe = params == null ? Collections.emptyMap() : params;
		return db.read(tx -> {
			Row campaign = Harness.campaign(tx, campaignRef);
			String sheetRef = str(safe, "sheet");
			boolean isOverview = Boolean.TRUE.equals(optBool(safe, "overview")) || (sheetRef != null
					&& ("world".equalsIgnoreCase(sheetRef.trim()) || "overview".equalsIgnoreCase(sheetRef.trim())));
			if (!isOverview && (sheetRef == null || sheetRef.isBlank())) {
				throw RpgException.validation(List.of(
						new Violation("sheet", "REQUIRED", "sheet is required (sheet:N or 'world' for overview).")));
			}
			String alongKey = str(safe, "along");
			String audience = CartoStyle.normalizeAudience(str(safe, "audience"));
			int cursor = parseCursor(str(safe, "cursor"));

			CartoChecker.ResolvedSheet rs;
			List<WorldTileOverview.TilePlacement> overviewTiles = null;
			ExtentFt windowFt = null;
			if (isOverview) {
				WorldTileOverview.ComposedOverview composed = WorldTileOverview.composeOverview(tx, campaign,
						optStringList(safe, "sheets"), audience, null, true);
				rs = composed.resolvedSheet();
				overviewTiles = composed.tiles();
				if (safe.get("window") != null) {
					var v = new ArrayList<Violation>();
					windowFt = parseExtent(safe.get("window"), rs.unit, v, "window");
					if (!v.isEmpty()) {
						throw RpgException.validation(v);
					}
				}
			} else {
				Row sheet = requireSheet(tx, cid, sheetRef);
				Unit unit = Unit.valueOf(sheet.str("unit"));
				if (safe.get("window") != null) {
					var v = new ArrayList<Violation>();
					windowFt = parseExtent(safe.get("window"), unit, v, "window");
					if (!v.isEmpty()) {
						throw RpgException.validation(v);
					}
				}
				rs = CartoChecker.resolve(tx, sheet);
			}

			Map<String, Object> desc = Cartographer.describe(rs, windowFt, alongKey, audience);
			if (isOverview && overviewTiles != null) {
				desc.put("sheet", "world");
				desc.put("tile_count", overviewTiles.size());
				var tList = new ArrayList<Map<String, Object>>(overviewTiles.size());
				for (WorldTileOverview.TilePlacement t : overviewTiles) {
					var tm = new LinkedHashMap<String, Object>();
					tm.put("sheet", t.sheetRef());
					tm.put("title", t.title());
					tm.put("status", t.status());
					tm.put("world_extent", t.worldExtentFt().toUnitMap(rs.unit));
					tList.add(tm);
				}
				desc.put("tiles", tList);
			} else {
				desc.put("revision", rs.sheet.lng("revision"));
			}

			String prose = String.valueOf(desc.getOrDefault("prose", ""));
			int maxProse = CartoSchema.MAX_READ_PAGE_CHARS - 320;
			if (cursor > 0 || prose.length() > maxProse) {
				int start = Math.min(cursor, prose.length());
				int end = Math.min(prose.length(), start + maxProse);
				desc.put("prose", prose.substring(start, end));
				if (end < prose.length()) {
					desc.put("next_cursor", Integer.toString(end));
				}
			}
			return desc;
		});
	}

	// =========================================================================
	// RENDER (read-only vector SVG + raster PNG for render_map(sheet:N))
	// =========================================================================

	public record SheetRenderResponse(Map<String, Object> payload, byte[] png) {
	}

	private static final Set<String> SHEET_RENDER_OPTIONS = initSheetRenderOptions();

	private static Set<String> initSheetRenderOptions() {
		var s = new LinkedHashSet<String>();
		s.add("format");
		s.add("window");
		s.add("as_of");
		s.add("width_px");
		s.add("text_mode");
		s.add("inline_svg");
		s.add("overview");
		s.add("sheets");
		s.add("show_tile_grid");
		return Collections.unmodifiableSet(s);
	}

	private static final int MAX_INLINE_SVG_BYTES = 60_000;

	public SheetRenderResponse renderSheet(
		String campaignRef, String sheetRef, String audienceRaw, Integer levelParam, Map<String, Object> optionsRaw,
		boolean includeImage) {
		long cid = Ref.id(campaignRef, Ref.CAMPAIGN);
		String audience = CartoStyle.normalizeAudience(audienceRaw);
		Map<String, Object> opts = optionsRaw == null ? Collections.emptyMap() : optionsRaw;

		var violations = new ArrayList<Violation>();
		if (levelParam != null) {
			violations.add(new Violation("level", "UNSUPPORTED_OPTION",
					"Option 'level' is for tactical maps only. Sheet render options are: format, window, as_of, width_px, text_mode, inline_svg."));
		}
		for (String k : opts.keySet()) {
			if (!SHEET_RENDER_OPTIONS.contains(k)) {
				violations.add(new Violation("options." + k, "UNSUPPORTED_OPTION", "Option '" + k
						+ "' is not valid for a world_map sheet (tactical-only or unknown). "
						+ "Use sheet options: format (PNG|SVG|BOTH), window, as_of, width_px (16..2048), text_mode (OUTLINES|LIVE_TEXT), inline_svg."));
			}
		}

		String formatRaw = str(opts, "format");
		String format;
		if (formatRaw == null || formatRaw.isBlank()) {
			format = includeImage ? "BOTH" : "SVG";
		} else {
			format = formatRaw.trim().toUpperCase(Locale.ROOT);
			if (!List.of("PNG", "SVG", "BOTH").contains(format)) {
				violations.add(new Violation("options.format", "INVALID_ENUM",
						"format must be PNG, SVG or BOTH; got '" + formatRaw + "'."));
			}
		}

		int widthPx = VectorRasterizer.DEFAULT_LONG_SIDE;
		if (opts.containsKey("width_px") && opts.get("width_px") != null) {
			Integer w = optInt(opts, "width_px", violations, "options.width_px");
			if (w != null) {
				if (w < 16 || w > VectorRasterizer.MAX_LONG_SIDE) {
					violations.add(new Violation("options.width_px", "OUT_OF_RANGE",
							"width_px must be between 16 and " + VectorRasterizer.MAX_LONG_SIDE + "."));
				} else {
					widthPx = w;
				}
			}
		}

		TextMode textMode = TextMode.OUTLINES;
		if (opts.containsKey("text_mode") && opts.get("text_mode") != null) {
			String tm = str(opts, "text_mode");
			if (tm == null || !List.of("OUTLINES", "LIVE_TEXT").contains(tm.trim().toUpperCase(Locale.ROOT))) {
				violations.add(new Violation("options.text_mode", "INVALID_ENUM",
						"text_mode must be OUTLINES or LIVE_TEXT; got '" + opts.get("text_mode") + "'."));
			} else {
				textMode = TextMode.valueOf(tm.trim().toUpperCase(Locale.ROOT));
			}
		}

		boolean inlineSvg = false;
		if (opts.containsKey("inline_svg") && opts.get("inline_svg") != null) {
			Boolean b = optBool(opts, "inline_svg");
			if (b == null) {
				violations.add(new Violation("options.inline_svg", "INVALID_TYPE", "inline_svg must be a boolean."));
			} else {
				inlineSvg = b;
			}
		}

		Integer asOfDay = opts.containsKey("as_of") ? parseDay(opts.get("as_of"), violations, "options.as_of") : null;
		if (!violations.isEmpty()) {
			throw RpgException.validation(violations);
		}

		boolean isOverview = Boolean.TRUE.equals(optBool(opts, "overview")) || (sheetRef != null
				&& ("world".equalsIgnoreCase(sheetRef.trim()) || "overview".equalsIgnoreCase(sheetRef.trim())));
		boolean showTileGrid = !Boolean.FALSE.equals(optBool(opts, "show_tile_grid"));
		List<String> explicitSheets = optStringList(opts, "sheets");

		record Snapshot(Row campaign, CartoChecker.ResolvedSheet resolved, ExtentFt windowFt,
				WorldTileOverview.OverviewSpec overviewSpec) {
		}
		Snapshot snap = db.read(tx -> {
			Row campaign = Harness.campaign(tx, campaignRef);
			if (isOverview) {
				WorldTileOverview.ComposedOverview composed = WorldTileOverview.composeOverview(tx, campaign,
						explicitSheets, audience, asOfDay, showTileGrid);
				ExtentFt winFt = null;
				if (opts.get("window") != null) {
					var v = new ArrayList<Violation>();
					winFt = parseExtent(opts.get("window"), composed.resolvedSheet().unit, v, "options.window");
					if (!v.isEmpty()) {
						throw RpgException.validation(v);
					}
				}
				return new Snapshot(campaign, composed.resolvedSheet(), winFt, composed.spec());
			}
			Row sheet = requireSheet(tx, cid, sheetRef);
			Unit unit = Unit.valueOf(sheet.str("unit"));
			ExtentFt winFt = null;
			if (opts.get("window") != null) {
				var v = new ArrayList<Violation>();
				winFt = parseExtent(opts.get("window"), unit, v, "options.window");
				if (!v.isEmpty()) {
					throw RpgException.validation(v);
				}
			}
			return new Snapshot(campaign, CartoChecker.resolve(tx, sheet, asOfDay), winFt, null);
		});

		CartoFont font = Cartographer.sharedFont();
		Cartographer.RenderResult rendered = Cartographer.render(snap.resolved, audience, snap.windowFt, asOfDay, font,
				snap.overviewSpec);
		long sheetId = isOverview ? 0L : snap.resolved.sheet.id();
		long rev = snap.resolved.sheet.lng("revision");
		boolean defaultPicture = !isOverview && snap.windowFt == null && asOfDay == null
				&& textMode == TextMode.OUTLINES;
		String resourceUri = "rpg://campaigns/" + cid + "/sheets/" + sheetId + "/" + audience.toLowerCase(Locale.ROOT)
				+ ".svg";

		boolean produceSvg = inlineSvg || "SVG".equals(format) || "BOTH".equals(format);
		boolean producePng = includeImage && ("PNG".equals(format) || "BOTH".equals(format));

		String svgText = null;
		byte[] svgBytes = null;
		Path svgPath = null;
		if (produceSvg) {
			svgText = SvgWriter.write(rendered.drawingList(), font, textMode);
			svgBytes = svgText.getBytes(StandardCharsets.UTF_8);
			if (inlineSvg && svgBytes.length >= MAX_INLINE_SVG_BYTES) {
				throw RpgException.validation(List.of(new Violation("options.inline_svg", "SIZE_LIMIT",
						"SVG is " + svgBytes.length + " bytes (inline_svg limit is " + MAX_INLINE_SVG_BYTES
								+ " bytes). Omit inline_svg and read the exported file or MCP resource URI instead.")));
			}
			String optHash = defaultPicture ? null : optionsHash(snap.windowFt, asOfDay, textMode);
			svgPath = writeSvgExportAndPrune(cid, sheetId, rev, audience, optHash, svgBytes);
		}

		byte[] pngBytes = null;
		int pngW = 0;
		int pngH = 0;
		if (producePng) {
			Raster raster = VectorRasterizer.rasterize(rendered.drawingList(), font, widthPx);
			pngW = raster.width();
			pngH = raster.height();
			pngBytes = PngCodec.encodeRgb(raster);
			if (pngBytes.length > CartoStyle.PNG_HARD_CAP_BYTES) {
				int smaller = Math.max(256, widthPx / 2);
				throw RpgException.validation(List.of(new Violation("options.width_px", "SIZE_LIMIT",
						"Rendered PNG is " + pngBytes.length + " bytes (hard cap is " + CartoStyle.PNG_HARD_CAP_BYTES
								+ " bytes). Retry with width_px: " + smaller + " or format: 'SVG'.")));
			}
		}

		var out = new LinkedHashMap<String, Object>();
		out.put("sheet", isOverview ? "world" : sheetRef);
		if (isOverview && snap.overviewSpec != null) {
			out.put("tile_count", snap.overviewSpec.tiles().size());
			out.put("tiles",
					snap.overviewSpec.tiles().stream().map(WorldTileOverview.TilePlacement::sheetRef).toList());
		}
		out.put("revision", rev);
		out.put("audience", audience);
		if (asOfDay != null) {
			out.put("as_of", "Day " + asOfDay);
		}
		out.put("renderer", CartoStyle.RENDERER_VERSION);
		out.put("style", CartoStyle.STYLE_VERSION);
		if (produceSvg) {
			var svgInfo = new LinkedHashMap<String, Object>();
			svgInfo.put("path", svgPath.toString());
			if (defaultPicture) {
				svgInfo.put("uri", resourceUri);
			}
			svgInfo.put("bytes", svgBytes.length);
			out.put("svg", svgInfo);
		} else if (defaultPicture) {
			var svgInfo = new LinkedHashMap<String, Object>();
			svgInfo.put("uri", resourceUri);
			out.put("svg", svgInfo);
		}
		if (producePng) {
			var pngInfo = new LinkedHashMap<String, Object>();
			pngInfo.put("width", pngW);
			pngInfo.put("height", pngH);
			pngInfo.put("bytes", pngBytes.length);
			out.put("png", pngInfo);
		}
		var labelInfo = new LinkedHashMap<String, Object>();
		labelInfo.put("placed", rendered.placedLabels().size());
		labelInfo.put("dropped", rendered.droppedLabels().size());
		if (!rendered.droppedLabels().isEmpty()) {
			var droppedKeys = new ArrayList<String>();
			for (int i = 0; i < Math.min(8, rendered.droppedLabels().size()); i++) {
				droppedKeys.add(String.valueOf(rendered.droppedLabels().get(i).get("key")));
			}
			labelInfo.put("dropped_keys", droppedKeys);
		}
		out.put("labels", labelInfo);
		out.put("summary", rendered.summary());
		if (!rendered.renderFindings().isEmpty()) {
			var fList = new ArrayList<Map<String, Object>>();
			int cap = Math.min(CartoSchema.MAX_MUTATION_FINDINGS, rendered.renderFindings().size());
			for (int i = 0; i < cap; i++) {
				fList.add(rendered.renderFindings().get(i).toMap());
			}
			out.put("findings", fList);
			if (rendered.renderFindings().size() > cap) {
				out.put("remaining_findings", rendered.renderFindings().size() - cap);
			}
		}
		out.put("meta", compactMeta(snap.campaign));

		Map<String, Object> bounded = enforceRenderBudget(out);
		if (inlineSvg && svgText != null) {
			bounded = new LinkedHashMap<>(bounded);
			bounded.put("inline_svg", svgText);
		}
		return new SheetRenderResponse(bounded, pngBytes);
	}

	/**
	 * Renders a sheet's live SVG at its current revision with default options for the
	 * {@code rpg://campaigns/{campaign}/sheets/{sheet}/{audience}.svg} MCP resource template.
	 */
	public String renderSheetSvgResource(String campaignParam, String sheetParam, String audienceParam) {
		long cid = parseIdOrRef(campaignParam, Ref.CAMPAIGN);
		long sid = parseIdOrRef(sheetParam, Ref.SHEET);
		String audience = CartoStyle.normalizeAudience(audienceParam);
		String campaignRef = Ref.of(Ref.CAMPAIGN, cid);
		String sheetRef = Ref.of(Ref.SHEET, sid);
		CartoChecker.ResolvedSheet rs = db.read(tx -> {
			Harness.campaign(tx, campaignRef);
			Row sheet = requireSheet(tx, cid, sheetRef);
			return CartoChecker.resolve(tx, sheet);
		});
		CartoFont font = Cartographer.sharedFont();
		Cartographer.RenderResult rendered = Cartographer.render(rs, audience, null, null, font);
		return SvgWriter.write(rendered.drawingList(), font, TextMode.OUTLINES);
	}

	private static long parseIdOrRef(String raw, String prefix) {
		if (raw == null || raw.isBlank()) {
			throw RpgException.invalidArgument("Missing " + prefix + " identifier.");
		}
		String trimmed = raw.trim();
		if (trimmed.startsWith(prefix + ":")) {
			return Ref.id(trimmed, prefix);
		}
		try {
			long id = Long.parseLong(trimmed);
			if (id <= 0L) {
				throw RpgException.invalidArgument("Invalid " + prefix + " identifier '" + raw + "'.");
			}
			return id;
		} catch (NumberFormatException e) {
			throw RpgException.invalidArgument("Invalid " + prefix + " identifier '" + raw + "'.");
		}
	}

	private static String optionsHash(ExtentFt windowFt, Integer asOfDay, TextMode textMode) {
		var m = new LinkedHashMap<String, Object>();
		if (windowFt != null) {
			m.put("window", windowFt.toFeetMap());
		}
		if (asOfDay != null) {
			m.put("as_of", asOfDay);
		}
		if (textMode != TextMode.OUTLINES) {
			m.put("text_mode", textMode.name());
		}
		return Json.hash(m).substring(0, 8);
	}

	private Path writeSvgExportAndPrune(
		long cid, long sheetId, long rev, String audience, String optHash, byte[] svgBytes) {
		Path dir = dataDirectory.resolve("campaigns").resolve(Long.toString(cid)).resolve("exports").resolve("maps")
				.normalize();
		if (!dir.startsWith(dataDirectory)) {
			throw RpgException.invalidArgument("Invalid map export directory.");
		}
		String fileName = "sheet-" + sheetId + "-r" + rev + "-" + audience.toLowerCase(Locale.ROOT)
				+ (optHash != null ? "-" + optHash : "") + ".svg";
		Path target = dir.resolve(fileName).normalize();
		if (!target.startsWith(dir)) {
			throw RpgException.invalidArgument("Invalid map export file path.");
		}
		try {
			Files.createDirectories(dir);
			Files.write(target, svgBytes);
			String prefix = "sheet-" + sheetId + "-r";
			try (Stream<Path> files = Files.list(dir)) {
				for (Path p : files.toList()) {
					String name = p.getFileName().toString();
					if (!name.startsWith(prefix) || !name.endsWith(".svg")) {
						continue;
					}
					int dash = name.indexOf('-', prefix.length());
					if (dash <= prefix.length()) {
						continue;
					}
					try {
						long fileRev = Long.parseLong(name.substring(prefix.length(), dash));
						if (fileRev < rev - 1L) {
							Files.deleteIfExists(p);
						}
					} catch (NumberFormatException ignored) {
					}
				}
			}
			return target;
		} catch (IOException e) {
			throw RpgException.invalidArgument("Cannot write map SVG export: " + e.getMessage());
		}
	}

	private static Map<String, Object> enforceRenderBudget(Map<String, Object> reply) {
		if (Json.write(reply).length() <= CartoSchema.MAX_MUTATION_REPLY_CHARS) {
			return reply;
		}
		var trimmed = new LinkedHashMap<>(reply);
		if (trimmed.get("findings") instanceof List<?> f && !f.isEmpty()) {
			int total = f.size() + (trimmed.get("remaining_findings") instanceof Number n ? n.intValue() : 0);
			trimmed.put("findings", List.of());
			trimmed.put("remaining_findings", total);
		}
		if (Json.write(trimmed).length() <= CartoSchema.MAX_MUTATION_REPLY_CHARS) {
			return trimmed;
		}
		if (trimmed.get("summary") instanceof String s && s.length() > 300) {
			trimmed.put("summary", s.substring(0, 297) + "...");
		}
		return trimmed;
	}

	private static void paginateInto(Map<String, Object> out, String field, List<?> items, int offset, int maxChars) {
		var page = new ArrayList<Object>();
		out.put(field, page);
		int used = Json.write(out).length() + 48;
		int nextIdx = offset;
		for (int i = offset; i < items.size(); i++) {
			Object item = items.get(i);
			int itemSize = Json.write(item).length() + 1;
			if (!page.isEmpty() && used + itemSize > maxChars) {
				break;
			}
			page.add(item);
			used += itemSize;
			nextIdx = i + 1;
		}
		if (nextIdx < items.size()) {
			out.put("next_cursor", Integer.toString(nextIdx));
		}
	}

	private static void packFactsSection(Map<String, Object> out, String field, List<?> items, int budget) {
		if (items.isEmpty()) {
			out.put(field, List.of());
			return;
		}
		var page = new ArrayList<Object>();
		int used = 24;
		for (Object item : items) {
			int sz = Json.write(item).length() + 1;
			if (!page.isEmpty() && used + sz > budget) {
				out.put(field + "_truncated", items.size() - page.size());
				break;
			}
			page.add(item);
			used += sz;
		}
		out.put(field, page);
	}

	private static Map<String, Object> trimFactsToBudget(Map<String, Object> out) {
		if (Json.write(out).length() <= CartoSchema.MAX_READ_PAGE_CHARS) {
			return out;
		}
		for (String field : List.of("gaps", "location_facts", "fixed_sizes", "connections", "children")) {
			if (out.get(field) instanceof List<?> list && list.size() > 3) {
				var trimmed = new ArrayList<>(list);
				while (trimmed.size() > 1 && Json.write(out).length() > CartoSchema.MAX_READ_PAGE_CHARS) {
					trimmed.remove(trimmed.size() - 1);
					out.put(field, trimmed);
					out.put(field + "_truncated", list.size() - trimmed.size());
				}
			}
		}
		return out;
	}

	private static double[] measureRoomFeet(Map<?, ?> rm) {
		if (rm.get("width_ft") instanceof Number w && rm.get("height_ft") instanceof Number h) {
			return new double[] {w.doubleValue(), h.doubleValue()};
		}
		if (rm.get("polygon_ft") instanceof List<?> poly && poly.size() >= 3) {
			double minX = Double.POSITIVE_INFINITY;
			double minY = Double.POSITIVE_INFINITY;
			double maxX = Double.NEGATIVE_INFINITY;
			double maxY = Double.NEGATIVE_INFINITY;
			for (Object o : poly) {
				if (o instanceof List<?> pt && pt.size() >= 2 && pt.get(0) instanceof Number x
						&& pt.get(1) instanceof Number y) {
					minX = Math.min(minX, x.doubleValue());
					minY = Math.min(minY, y.doubleValue());
					maxX = Math.max(maxX, x.doubleValue());
					maxY = Math.max(maxY, y.doubleValue());
				}
			}
			if (Double.isFinite(minX) && maxX > minX && maxY > minY) {
				return new double[] {maxX - minX, maxY - minY};
			}
		}
		if (rm.get("bounds_ft") instanceof List<?> b && b.size() == 4 && b.get(2) instanceof Number w
				&& b.get(3) instanceof Number h) {
			return new double[] {w.doubleValue(), h.doubleValue()};
		}
		return null;
	}

	private static double[] measureBoundsFeet(Map<String, Object> doc) {
		if (doc.get("bounds_ft") instanceof List<?> b && b.size() == 4 && b.get(2) instanceof Number w
				&& b.get(3) instanceof Number h) {
			return new double[] {w.doubleValue(), h.doubleValue()};
		}
		if (doc.get("geometry") instanceof Map<?, ?> g && g.get("bounds_ft") instanceof List<?> b && b.size() == 4
				&& b.get(2) instanceof Number w && b.get(3) instanceof Number h) {
			return new double[] {w.doubleValue(), h.doubleValue()};
		}
		return null;
	}

	// =========================================================================
	// Element Validation & Conversion (Unit <-> Canonical Sheet-Relative Feet)
	// =========================================================================

	private record ValidatedElement(String key, KindSpec kindSpec, String name, String shortName,
			GeometryForm geometryForm, Map<String, Object> geometryFt, Long locationId, Long connectionId,
			String origin, List<String> sources, int rank, String visibility, Integer population,
			List<Map<String, Object>> facts, Map<String, Object> label, Map<String, Object> properties, String status,
			Integer sinceDay, Integer untilDay, Integer dueDay, String dueLabel, String characterText,
			List<String> accept, String replacesKey, String extendsKey, boolean explicitSince, boolean explicitUntil,
			boolean explicitDue) {
	}

	private ValidatedElement validateElement(
		Tx tx, long cid, Row sheet, Unit unit, ExtentFt extentFt, Map<String, Row> existingByKey,
		Map<String, String> batchKindByKey, List<Map<String, Object>> batchElements, Map<String, Object> el, int idx,
		List<Violation> violations) {
		String prefix = "elements[" + idx + "]";
		String key = str(el, "key");
		if (!CartoSchema.isValidKey(key)) {
			return null;
		}
		Row existing = existingByKey.get(key);

		String rawKind = str(el, "kind");
		if (rawKind == null || rawKind.isBlank()) {
			if (existing != null) {
				rawKind = existing.str("kind");
			} else {
				violations.add(new Violation(prefix + ".kind", "REQUIRED", "kind is required."));
				return null;
			}
		}
		KindSpec ks = CartoSchema.kind(rawKind);
		if (ks == null) {
			violations.add(new Violation(prefix + ".kind", "UNKNOWN_KIND", "Unknown kind '" + rawKind
					+ "'. Nearest known kinds: " + CartoSchema.nearestKinds(rawKind, 3) + "."));
			return null;
		}

		// Location / connection bindings
		Long locationId = existing == null ? null : existing.lng("location_id");
		Row boundLocation = null;
		if (el.containsKey("location_ref")) {
			String lref = str(el, "location_ref");
			if (lref == null || lref.isBlank()) {
				locationId = null;
			} else {
				boundLocation = loadCampaignLocation(tx, cid, lref, violations, prefix + ".location_ref");
				locationId = boundLocation == null ? null : boundLocation.id();
			}
		} else if (locationId != null) {
			boundLocation = tx.find("location", locationId).orElse(null);
		}

		Long connectionId = existing == null ? null : existing.lng("connection_id");
		if (el.containsKey("connection_ref")) {
			String cref = str(el, "connection_ref");
			if (cref == null || cref.isBlank()) {
				connectionId = null;
			} else {
				Row conn = loadCampaignConnection(tx, cid, cref, violations, prefix + ".connection_ref");
				connectionId = conn == null ? null : conn.id();
			}
		}

		// Name (inherits from bound location if omitted)
		String name = str(el, "name");
		if (name == null) {
			if (existing != null) {
				name = existing.str("name");
			} else if (boundLocation != null) {
				name = boundLocation.str("name");
			} else {
				name = "";
			}
		}
		if (ks.requiresName() && name.isBlank()) {
			violations.add(
					new Violation(prefix + ".name", "REQUIRED", ks.name() + " requires a name (or a location_ref)."));
		}
		String shortName = el.containsKey("short_name") ? str(el, "short_name")
				: (existing == null ? null : existing.str("short_name"));

		// Origin
		String origin = str(el, "origin");
		if (origin == null || origin.isBlank()) {
			if (existing != null) {
				origin = existing.str("origin");
			} else {
				violations.add(new Violation(prefix + ".origin", "REQUIRED",
						"origin is required (ESTABLISHED, ASSUMED or INVENTED)."));
				origin = "ASSUMED";
			}
		} else {
			origin = origin.trim().toUpperCase(Locale.ROOT);
			if (!CartoSchema.ORIGINS.contains(origin)) {
				violations.add(new Violation(prefix + ".origin", "INVALID_ENUM",
						"origin must be ESTABLISHED, ASSUMED or INVENTED; got '" + origin + "'."));
			}
		}

		// Sources
		List<String> sources = el.containsKey("sources") ? optStringList(el, "sources")
				: (existing == null ? List.of() : readStringList(existing.str("sources_json")));
		if (sources == null) {
			sources = List.of();
		}

		// Rank
		int rank = existing == null ? ks.defaultRank() : existing.intOr("rank", ks.defaultRank());
		if (el.containsKey("rank") && el.get("rank") != null) {
			Integer r = optInt(el, "rank", violations, prefix + ".rank");
			if (r != null) {
				if (r < 1 || r > 5) {
					violations.add(new Violation(prefix + ".rank", "OUT_OF_RANGE", "rank must be 1..5."));
				} else {
					rank = r;
				}
			}
		}

		// Visibility (defaults to PARTY_KNOWN)
		String visibility = str(el, "visibility");
		if (visibility == null || visibility.isBlank()) {
			if (existing != null) {
				visibility = existing.str("visibility");
			} else {
				visibility = "PARTY_KNOWN";
			}
		} else {
			visibility = visibility.trim().toUpperCase(Locale.ROOT);
			if (!CartoSchema.VISIBILITIES.contains(visibility)) {
				violations.add(new Violation(prefix + ".visibility", "INVALID_ENUM",
						"visibility must be PARTY_KNOWN or GM_ONLY; got '" + visibility + "'."));
			}
		}

		// Population
		Integer population = existing == null ? null : existing.integer("population");
		if (el.containsKey("population")) {
			if (el.get("population") == null) {
				population = null;
			} else {
				Integer p = optInt(el, "population", violations, prefix + ".population");
				if (p != null && p < 0) {
					violations.add(
							new Violation(prefix + ".population", "OUT_OF_RANGE", "population cannot be negative."));
				} else {
					population = p;
				}
			}
		}

		// Status & life-cycle dates
		String status = str(el, "status");
		if (status == null || status.isBlank()) {
			status = existing == null ? "STANDING" : existing.str("status");
		} else {
			status = status.trim().toUpperCase(Locale.ROOT);
			if (!CartoSchema.STATUSES.contains(status)) {
				violations.add(new Violation(prefix + ".status", "INVALID_ENUM",
						"status must be one of " + CartoSchema.STATUSES + "; got '" + status + "'."));
			}
		}
		boolean explicitSince = el.containsKey("since");
		boolean explicitUntil = el.containsKey("until");
		boolean explicitDue = el.containsKey("due") || el.containsKey("due_label");
		Integer sinceDay = explicitSince ? parseDay(el.get("since"), violations, prefix + ".since")
				: (existing == null ? null : existing.integer("since_day"));
		Integer untilDay = explicitUntil ? parseDay(el.get("until"), violations, prefix + ".until")
				: (existing == null ? null : existing.integer("until_day"));
		Integer dueDay = existing == null ? null : existing.integer("due_day");
		String dueLabel = existing == null ? null : existing.str("due_label");
		if (el.containsKey("due")) {
			Object rawDue = el.get("due");
			if (rawDue == null) {
				dueDay = null;
				if (!el.containsKey("due_label")) {
					dueLabel = null;
				}
			} else if (rawDue instanceof String ds && !ds.isBlank() && !looksLikeDayString(ds)) {
				dueDay = null;
				dueLabel = ds.trim();
			} else {
				dueDay = parseDay(rawDue, violations, prefix + ".due");
				if (!el.containsKey("due_label") && existing != null && existing.isNull("due_day")) {
					dueLabel = null;
				}
			}
		}
		if (el.containsKey("due_label")) {
			dueLabel = str(el, "due_label");
		}

		// Geometry: exactly one form required for new elements (or inherit existing on metadata-only update)
		List<GeometryForm> presentForms = CartoSchema.detectGeometryForms(el);
		GeometryForm geomForm;
		Map<String, Object> geometryFt;
		String autoExpandedPlan = null;
		if (presentForms.size() > 1) {
			violations.add(new Violation(prefix, "MULTIPLE_GEOMETRY_FORMS",
					"Element '" + key + "' specifies multiple geometry forms "
							+ presentForms.stream().map(GeometryForm::field).toList() + "; supply exactly one."));
			return null;
		} else if (presentForms.isEmpty()) {
			if (existing == null) {
				violations.add(new Violation(prefix, "REQUIRED_GEOMETRY",
						"Element '" + key + "' (" + ks.name() + ") requires one geometry form from "
								+ ks.forms().stream().map(GeometryForm::field).toList() + "."));
				return null;
			}
			geomForm = GeometryForm.valueOf(existing.str("geometry_form"));
			geometryFt = existing.map("geometry_ft_json");
		} else {
			geomForm = presentForms.get(0);
			if (!ks.forms().contains(geomForm)) {
				violations.add(new Violation(prefix + "." + geomForm.field(), "INVALID_GEOMETRY_FORM",
						ks.name() + " does not accept geometry form '" + geomForm.field() + "'; allowed: "
								+ ks.forms().stream().map(GeometryForm::field).toList() + "."));
				return null;
			}
			ExtentFt geomBounds = allowsLinearEdgeBleed(ks.name(), geomForm) ? bleedExtent(extentFt, 0.10) : extentFt;
			if ("BUILDING".equals(ks.name()) && geomForm == GeometryForm.AT) {
				double[] ptFt = parsePointToFeet(el.get("at"), unit, geomBounds, prefix + ".at", violations);
				String bUse = str(el, "use");
				if (bUse == null && existing != null
						&& existing.map("properties_json").get("use") instanceof String su) {
					bUse = su;
				}
				String bPlan = str(el, "plan");
				if (bPlan == null && existing != null
						&& existing.map("properties_json").get("plan") instanceof String sp) {
					bPlan = sp;
				}
				double rot = el.get("rotate") instanceof Number rn ? rn.doubleValue() : 0.0;
				double sc = el.get("scale") instanceof Number sn ? sn.doubleValue() : 1.0;
				double cxFt = ptFt != null ? ptFt[0] : 0.0;
				double cyFt = ptFt != null ? ptFt[1] : 0.0;
				CartoTemplates.ExpandedBuilding exp = CartoTemplates.expandAtBuilding(bUse, bPlan, cxFt, cyFt, rot, sc);
				geomForm = GeometryForm.valueOf(exp.geomForm());
				geometryFt = exp.geomFt();
				autoExpandedPlan = exp.plan();
			} else {
				geometryFt = parseGeometryToFeet(el, geomForm, unit, geomBounds, existingByKey, batchKindByKey, prefix,
						violations);
			}
		}

		// Kind-specific properties & required fields
		Map<String, Object> properties = existing == null ? new LinkedHashMap<>()
				: new LinkedHashMap<>(existing.map("properties_json"));
		if (autoExpandedPlan != null && !el.containsKey("plan")) {
			properties.put("plan", autoExpandedPlan);
		}
		if (geometryFt != null && geometryFt.get("at") instanceof List<?> atPt && atPt.size() == 2
				&& atPt.get(0) instanceof Number ax && atPt.get(1) instanceof Number ay) {
			if (ks.requiredFields().contains("crosses") && !el.containsKey("crosses")
					&& !properties.containsKey("crosses")) {
				List<String> targetKinds = "PASS".equals(ks.name()) ? List.of("MOUNTAINS", "RIDGE", "HILLS", "CLIFF")
						: List.of("RIVER", "STREAM", "LAKE", "COAST");
				String inferred = inferPointTargetKey(ax.doubleValue(), ay.doubleValue(), targetKinds, unit, extentFt,
						existingByKey, batchElements);
				if (inferred != null) {
					properties.put("crosses", inferred);
				}
			} else if (ks.requiredFields().contains("wall") && !el.containsKey("wall")
					&& !properties.containsKey("wall")) {
				String inferred = inferPointTargetKey(ax.doubleValue(), ay.doubleValue(), List.of("WALL"), unit,
						extentFt, existingByKey, batchElements);
				if (inferred != null) {
					properties.put("wall", inferred);
				}
			}
		}
		validateKindProperties(el, ks, unit, extentFt, properties, prefix, violations);

		// Facts, label, character, accept, lineage
		List<Map<String, Object>> facts = el.containsKey("facts") ? parseFacts(el.get("facts"), prefix, violations)
				: (existing == null ? List.of() : readMapList(existing.str("facts_json")));
		Map<String, Object> label = el.containsKey("label") ? parseLabel(el.get("label"), unit, prefix, violations)
				: (existing == null ? Collections.emptyMap() : existing.map("label_json"));
		String characterText = el.containsKey("character") ? str(el, "character")
				: (existing == null ? null : existing.str("character_text"));
		List<String> accept = el.containsKey("accept") ? optStringList(el, "accept")
				: (existing == null ? List.of() : readStringList(existing.str("accept_json")));
		if (accept == null) {
			accept = List.of();
		}
		String replacesKey = el.containsKey("replaces") ? str(el, "replaces")
				: (properties.get("replaces") instanceof String s ? s : null);
		String extendsKey = el.containsKey("extends") ? str(el, "extends")
				: (properties.get("extends") instanceof String s ? s : null);
		if (el.containsKey("replaces")) {
			if (replacesKey == null || replacesKey.isBlank()) {
				properties.remove("replaces");
				replacesKey = null;
			} else {
				properties.put("replaces", replacesKey);
			}
		}
		if (el.containsKey("extends")) {
			if (extendsKey == null || extendsKey.isBlank()) {
				properties.remove("extends");
				extendsKey = null;
			} else {
				properties.put("extends", extendsKey);
			}
		}

		return new ValidatedElement(key, ks, name, shortName, geomForm, geometryFt, locationId, connectionId, origin,
				sources, rank, visibility, population, facts, label, properties, status, sinceDay, untilDay, dueDay,
				dueLabel, characterText, accept, replacesKey, extendsKey, explicitSince, explicitUntil, explicitDue);
	}

	private Map<String, Object> parseGeometryToFeet(
		Map<String, Object> el, GeometryForm form, Unit unit, ExtentFt extentFt, Map<String, Row> existingByKey,
		Map<String, String> batchKindByKey, String prefix, List<Violation> violations) {
		var out = new LinkedHashMap<String, Object>();
		switch (form) {
		case AT -> {
			double[] ptFt = parsePointToFeet(el.get("at"), unit, extentFt, prefix + ".at", violations);
			if (ptFt != null) {
				out.put("at", List.of(ptFt[0], ptFt[1]));
			}
		}
		case PATH, OUTLINE -> {
			String field = form.field();
			List<List<Double>> ptsFt = parsePointListToFeet(el.get(field), unit, extentFt,
					form == GeometryForm.OUTLINE ? 3 : 2, prefix + "." + field, violations);
			out.put(field, ptsFt);
		}
		case VIA -> {
			Object raw = el.get("via");
			if (!(raw instanceof List<?> list) || list.size() < 2) {
				violations.add(new Violation(prefix + ".via", "INVALID_GEOMETRY",
						"via must be a list of at least 2 place keys or [x, y] points."));
			} else {
				var nodes = new ArrayList<Object>(list.size());
				for (int j = 0; j < list.size(); j++) {
					Object item = list.get(j);
					if (item instanceof String k) {
						validateViaPlaceKey(k, existingByKey, batchKindByKey, prefix + ".via[" + j + "]", violations);
						nodes.add(k);
					} else {
						double[] ptFt = parsePointToFeet(item, unit, extentFt, prefix + ".via[" + j + "]", violations);
						if (ptFt != null) {
							nodes.add(List.of(ptFt[0], ptFt[1]));
						}
					}
				}
				out.put("via", nodes);
			}
		}
		case PASSES -> {
			Object raw = el.get("passes");
			if (!(raw instanceof List<?> list) || list.isEmpty()) {
				violations.add(new Violation(prefix + ".passes", "INVALID_GEOMETRY",
						"passes must be a non-empty list of place keys (with optional source and mouth)."));
			} else {
				var keys = new ArrayList<String>(list.size());
				for (int j = 0; j < list.size(); j++) {
					Object item = list.get(j);
					if (!(item instanceof String k)) {
						violations.add(new Violation(prefix + ".passes[" + j + "]", "INVALID_GEOMETRY",
								"passes entries must be place keys."));
					} else {
						validateViaPlaceKey(k, existingByKey, batchKindByKey, prefix + ".passes[" + j + "]",
								violations);
						keys.add(k);
					}
				}
				out.put("passes", keys);
			}
			if (el.get("source") != null) {
				double[] src = parsePointToFeet(el.get("source"), unit, extentFt, prefix + ".source", violations);
				if (src != null) {
					out.put("source", List.of(src[0], src[1]));
				}
			}
			if (el.get("mouth") != null) {
				Object m = el.get("mouth");
				if (m instanceof String mKey) {
					out.put("mouth", mKey);
				} else {
					double[] mPt = parsePointToFeet(m, unit, extentFt, prefix + ".mouth", violations);
					if (mPt != null) {
						out.put("mouth", List.of(mPt[0], mPt[1]));
					}
				}
			}
		}
		case BLOB, RECT -> {
			String field = form.field();
			Map<String, Object> box = parseBoxToFeet(el.get(field), unit, extentFt, prefix + "." + field, violations);
			out.put(field, box);
		}
		case PARTS -> {
			Object raw = el.get("parts");
			if (!(raw instanceof List<?> list) || list.isEmpty()) {
				violations.add(new Violation(prefix + ".parts", "INVALID_GEOMETRY",
						"parts must be a non-empty list of {center, size, rotate?} rectangles."));
			} else {
				var parts = new ArrayList<Map<String, Object>>(list.size());
				for (int j = 0; j < list.size(); j++) {
					parts.add(parseBoxToFeet(list.get(j), unit, extentFt, prefix + ".parts[" + j + "]", violations));
				}
				out.put("parts", parts);
			}
		}
		}
		// Optional curve / corners / roughen modifiers preserved alongside geometry
		if (el.containsKey("curve") && el.get("curve") != null) {
			String c = str(el, "curve").trim().toUpperCase(Locale.ROOT);
			if (!CartoSchema.CURVES.contains(c)) {
				violations.add(new Violation(prefix + ".curve", "INVALID_ENUM",
						"curve must be SPLINE or STRAIGHT; got '" + c + "'."));
			} else {
				out.put("curve", c);
			}
		}
		if (el.containsKey("corners") && el.get("corners") != null) {
			if (el.get("corners") instanceof List<?> list) {
				var idxs = new ArrayList<Integer>();
				for (Object o : list) {
					if (o instanceof Number n) {
						idxs.add(n.intValue());
					} else {
						violations.add(new Violation(prefix + ".corners", "INVALID_TYPE",
								"corners must be a list of integer point indices."));
						break;
					}
				}
				out.put("corners", idxs);
			} else {
				violations.add(new Violation(prefix + ".corners", "INVALID_TYPE", "corners must be a list."));
			}
		}
		if (el.containsKey("roughen") && el.get("roughen") != null) {
			Double r = optDouble(el, "roughen", violations, prefix + ".roughen");
			if (r != null) {
				if (r < 0.0 || r > 0.5) {
					violations.add(
							new Violation(prefix + ".roughen", "OUT_OF_RANGE", "roughen must be between 0 and 0.5."));
				} else {
					out.put("roughen", r);
				}
			}
		}
		return out;
	}

	private void validateViaPlaceKey(
		String placeKey, Map<String, Row> existingByKey, Map<String, String> batchKindByKey, String path,
		List<Violation> violations) {
		String resolvedKind = batchKindByKey.get(placeKey);
		if (resolvedKind == null && existingByKey.containsKey(placeKey)) {
			resolvedKind = existingByKey.get(placeKey).str("kind");
		}
		if (resolvedKind == null) {
			violations.add(new Violation(path, "UNKNOWN_PLACE_KEY",
					"Referenced place key '" + placeKey + "' is not on the sheet or in this PUT batch."));
			return;
		}
		KindSpec ks = CartoSchema.kind(resolvedKind);
		boolean allowedNode = ks != null && (ks.isPlaceOrCrossing() || List
				.of("GATE", "BUILDING", "SQUARE", "PIER", "DOCK", "FOUNTAIN", "MONUMENT", "SHIP").contains(ks.name()));
		if (!allowedNode) {
			violations.add(new Violation(path, "NOT_A_PLACE",
					"Key '" + placeKey + "' has kind " + resolvedKind + " and cannot be used as a point node."));
		}
	}

	private static String inferPointTargetKey(
		double xFt, double yFt, List<String> targetKinds, Unit unit, ExtentFt extentFt, Map<String, Row> existingByKey,
		List<Map<String, Object>> batchElements) {
		double maxDistFt = Math.max(400.0, Math.max(extentFt.width(), extentFt.height()) * 0.08);
		String bestKey = null;
		double bestDist = maxDistFt;

		for (var entry : existingByKey.entrySet()) {
			Row r = entry.getValue();
			if (!targetKinds.contains(r.str("kind"))) {
				continue;
			}
			double d = distanceToStoredGeomFt(xFt, yFt, r.map("geometry_ft_json"), existingByKey);
			if (d <= bestDist) {
				bestDist = d;
				bestKey = entry.getKey();
			}
		}
		if (batchElements != null) {
			for (Map<String, Object> cand : batchElements) {
				String cKey = str(cand, "key");
				String rawKind = str(cand, "kind");
				if (cKey == null || rawKind == null) {
					continue;
				}
				String normKind = rawKind.trim().toUpperCase(Locale.ROOT);
				if (!targetKinds.contains(normKind)) {
					continue;
				}
				double d = distanceToRawElementFt(xFt, yFt, cand, unit);
				if (d <= bestDist) {
					bestDist = d;
					bestKey = cKey;
				}
			}
		}
		return bestKey;
	}

	private static double distanceToStoredGeomFt(
		double xFt, double yFt, Map<String, Object> geomFt, Map<String, Row> existingByKey) {
		if (geomFt == null) {
			return Double.POSITIVE_INFINITY;
		}
		if (geomFt.get("path") instanceof List<?> pathList) {
			double[][] pts = readFeetPts(pathList);
			return pts.length >= 2 ? CartoGeometry.distanceToPolyline(xFt, yFt, pts, false) : Double.POSITIVE_INFINITY;
		}
		if (geomFt.get("outline") instanceof List<?> outList) {
			double[][] pts = readFeetPts(outList);
			if (pts.length >= 3) {
				return CartoGeometry.pointInPolygon(xFt, yFt, pts) ? 0.0
						: CartoGeometry.distanceToPolyline(xFt, yFt, pts, true);
			}
		}
		if (geomFt.get("blob") instanceof Map<?, ?> blob) {
			return distanceToBoxFt(xFt, yFt, blob, 1.0);
		}
		if (geomFt.get("passes") instanceof List<?> passList) {
			var pts = new ArrayList<double[]>();
			addNodePtFt(geomFt.get("source"), existingByKey, pts);
			for (Object p : passList) {
				addNodePtFt(p, existingByKey, pts);
			}
			addNodePtFt(geomFt.get("mouth"), existingByKey, pts);
			if (pts.size() >= 2) {
				return CartoGeometry.distanceToPolyline(xFt, yFt, pts.toArray(double[][]::new), false);
			}
		}
		return Double.POSITIVE_INFINITY;
	}

	private static void addNodePtFt(Object node, Map<String, Row> existingByKey, List<double[]> out) {
		if (node instanceof List<?> l && l.size() == 2 && l.get(0) instanceof Number nx
				&& l.get(1) instanceof Number ny) {
			out.add(new double[] {nx.doubleValue(), ny.doubleValue()});
		} else if (node instanceof String k && existingByKey.containsKey(k)) {
			Map<String, Object> g = existingByKey.get(k).map("geometry_ft_json");
			if (g.get("at") instanceof List<?> l && l.size() == 2 && l.get(0) instanceof Number nx
					&& l.get(1) instanceof Number ny) {
				out.add(new double[] {nx.doubleValue(), ny.doubleValue()});
			}
		}
	}

	private static double distanceToRawElementFt(double xFt, double yFt, Map<String, Object> cand, Unit unit) {
		if (cand.get("path") instanceof List<?> pathList) {
			double[][] pts = readUnitPts(pathList, unit);
			return pts.length >= 2 ? CartoGeometry.distanceToPolyline(xFt, yFt, pts, false) : Double.POSITIVE_INFINITY;
		}
		if (cand.get("outline") instanceof List<?> outList) {
			double[][] pts = readUnitPts(outList, unit);
			if (pts.length >= 3) {
				return CartoGeometry.pointInPolygon(xFt, yFt, pts) ? 0.0
						: CartoGeometry.distanceToPolyline(xFt, yFt, pts, true);
			}
		}
		if (cand.get("blob") instanceof Map<?, ?> blob) {
			return distanceToBoxFt(xFt, yFt, blob, unit.toFeet(1.0));
		}
		return Double.POSITIVE_INFINITY;
	}

	private static double[][] readFeetPts(List<?> raw) {
		var out = new ArrayList<double[]>(raw.size());
		for (Object item : raw) {
			if (item instanceof List<?> pt && pt.size() == 2 && pt.get(0) instanceof Number nx
					&& pt.get(1) instanceof Number ny) {
				out.add(new double[] {nx.doubleValue(), ny.doubleValue()});
			}
		}
		return out.toArray(double[][]::new);
	}

	private static double[][] readUnitPts(List<?> raw, Unit unit) {
		var out = new ArrayList<double[]>(raw.size());
		for (Object item : raw) {
			if (item instanceof List<?> pt && pt.size() == 2 && pt.get(0) instanceof Number nx
					&& pt.get(1) instanceof Number ny) {
				out.add(new double[] {unit.toFeet(nx.doubleValue()), unit.toFeet(ny.doubleValue())});
			}
		}
		return out.toArray(double[][]::new);
	}

	private static double distanceToBoxFt(double xFt, double yFt, Map<?, ?> box, double scaleToFt) {
		if (box.get("center") instanceof List<?> c && c.size() == 2 && c.get(0) instanceof Number cx
				&& c.get(1) instanceof Number cy && box.get("size") instanceof List<?> s && s.size() == 2
				&& s.get(0) instanceof Number sw && s.get(1) instanceof Number sh) {
			double dx = StrictMath.abs(xFt - cx.doubleValue() * scaleToFt) - 0.5 * sw.doubleValue() * scaleToFt;
			double dy = StrictMath.abs(yFt - cy.doubleValue() * scaleToFt) - 0.5 * sh.doubleValue() * scaleToFt;
			return StrictMath.hypot(Math.max(0.0, dx), Math.max(0.0, dy));
		}
		return Double.POSITIVE_INFINITY;
	}

	private void validateKindProperties(
		Map<String, Object> el, KindSpec ks, Unit unit, ExtentFt extentFt, Map<String, Object> props, String prefix,
		List<Violation> violations) {
		// Required kind-specific fields
		for (String req : ks.requiredFields()) {
			Object v = el.containsKey(req) ? el.get(req) : props.get(req);
			if (v == null || (v instanceof String s && s.isBlank())) {
				violations.add(new Violation(prefix + "." + req, "REQUIRED", ks.name() + " requires '" + req + "'."));
			}
		}
		// Copy & validate recognized kind-specific fields
		if (el.containsKey("land_has") && el.get("land_has") != null) {
			Object lh = el.get("land_has");
			if (lh instanceof String s) {
				props.put("land_has", s.trim());
			} else {
				double[] pt = parsePointToFeet(lh, unit, extentFt, prefix + ".land_has", violations);
				if (pt != null) {
					props.put("land_has_ft", List.of(pt[0], pt[1]));
					props.remove("land_has");
				}
			}
		}
		if (el.containsKey("crosses") && el.get("crosses") != null) {
			props.put("crosses", String.valueOf(el.get("crosses")).trim());
		}
		if (el.containsKey("wall") && el.get("wall") != null) {
			props.put("wall", String.valueOf(el.get("wall")).trim());
		}
		if (el.containsKey("icon") && el.get("icon") != null) {
			String ic = String.valueOf(el.get("icon")).trim().toUpperCase(Locale.ROOT);
			if (!CartoSchema.landmarkIcons().containsKey(ic)) {
				violations.add(new Violation(prefix + ".icon", "INVALID_ENUM",
						"Unknown icon '" + ic + "'; use one of " + CartoSchema.landmarkIcons().keySet() + "."));
			} else {
				props.put("icon", ic);
			}
		}
		if (el.containsKey("clearing") && el.get("clearing") != null) {
			Double cl = optDouble(el, "clearing", violations, prefix + ".clearing");
			if (cl != null) {
				if (cl < 0.0) {
					violations.add(new Violation(prefix + ".clearing", "OUT_OF_RANGE", "clearing must be >= 0."));
				} else {
					props.put("clearing_ft", unit.toFeet(cl));
				}
			}
		}
		if (el.containsKey("width") && el.get("width") != null) {
			Double w = optDouble(el, "width", violations, prefix + ".width");
			if (w != null && w > 0.0) {
				props.put("width_ft", unit.toFeet(w));
			} else if (w != null) {
				violations.add(new Violation(prefix + ".width", "OUT_OF_RANGE", "width must be positive."));
			}
		}
		if (el.containsKey("water") && el.get("water") != null) {
			props.put("water", Boolean.TRUE.equals(optBool(el, "water")));
		}
		if (el.containsKey("color") && el.get("color") != null) {
			String col = String.valueOf(el.get("color")).trim().toUpperCase(Locale.ROOT);
			if (!CartoSchema.BORDER_COLORS.contains(col)) {
				violations.add(new Violation(prefix + ".color", "INVALID_ENUM",
						"color must be one of " + CartoSchema.BORDER_COLORS + "; got '" + col + "'."));
			} else {
				props.put("color", col);
			}
		}
		if (el.containsKey("mouth") && el.get("mouth") != null) {
			Object m = el.get("mouth");
			if (m instanceof String s) {
				props.put("mouth", s.trim());
			} else {
				double[] pt = parsePointToFeet(m, unit, extentFt, prefix + ".mouth", violations);
				if (pt != null) {
					props.put("mouth_ft", List.of(pt[0], pt[1]));
				}
			}
		}
		if (el.containsKey("density") && el.get("density") != null) {
			String d = String.valueOf(el.get("density")).trim().toUpperCase(Locale.ROOT);
			if (!CartoSchema.DENSITIES.contains(d)) {
				violations.add(new Violation(prefix + ".density", "INVALID_ENUM",
						"density must be LOW, MEDIUM or HIGH; got '" + d + "'."));
			} else {
				props.put("density", d);
			}
		}
		if (el.containsKey("surface") && el.get("surface") != null) {
			String s = String.valueOf(el.get("surface")).trim().toUpperCase(Locale.ROOT);
			if (!CartoSchema.SURFACES.contains(s)) {
				violations.add(new Violation(prefix + ".surface", "INVALID_ENUM",
						"surface must be one of " + CartoSchema.SURFACES + "; got '" + s + "'."));
			} else {
				props.put("surface", s);
			}
		}
		if (el.containsKey("use") && el.get("use") != null) {
			String u = String.valueOf(el.get("use")).trim().toUpperCase(Locale.ROOT);
			if (!CartoSchema.BUILDING_USES.contains(u)) {
				violations.add(new Violation(prefix + ".use", "INVALID_ENUM",
						"use must be one of " + CartoSchema.BUILDING_USES + "; got '" + u + "'."));
			} else {
				props.put("use", u);
			}
		}
		if (el.containsKey("roof") && el.get("roof") != null) {
			String r = String.valueOf(el.get("roof")).trim().toUpperCase(Locale.ROOT);
			if (!CartoSchema.ROOFS.contains(r)) {
				violations.add(new Violation(prefix + ".roof", "INVALID_ENUM",
						"roof must be one of " + CartoSchema.ROOFS + "; got '" + r + "'."));
			} else {
				props.put("roof", r);
			}
		}
		if (el.containsKey("roof_style") && el.get("roof_style") != null) {
			String rsStyle = String.valueOf(el.get("roof_style")).trim().toUpperCase(Locale.ROOT);
			if (!CartoSchema.ROOF_STYLES.contains(rsStyle)) {
				violations.add(new Violation(prefix + ".roof_style", "INVALID_ENUM",
						"roof_style must be one of " + CartoSchema.ROOF_STYLES + "; got '" + rsStyle + "'."));
			} else {
				props.put("roof_style", rsStyle);
			}
		}
		if (el.containsKey("plan") && el.get("plan") != null) {
			String pl = String.valueOf(el.get("plan")).trim().toUpperCase(Locale.ROOT);
			if (!CartoSchema.BUILDING_PLANS.contains(pl)) {
				violations.add(new Violation(prefix + ".plan", "INVALID_ENUM",
						"plan must be one of " + CartoSchema.BUILDING_PLANS + "; got '" + pl + "'."));
			} else {
				props.put("plan", pl);
			}
		}
		if (el.containsKey("vessel") && el.get("vessel") != null) {
			String v = String.valueOf(el.get("vessel")).trim().toUpperCase(Locale.ROOT);
			if (!CartoSchema.VESSEL_TYPES.contains(v)) {
				violations.add(new Violation(prefix + ".vessel", "INVALID_ENUM",
						"vessel must be one of " + CartoSchema.VESSEL_TYPES + "; got '" + v + "'."));
			} else {
				props.put("vessel", v);
			}
		}
		if (el.containsKey("length") && el.get("length") != null) {
			Double len = optDouble(el, "length", violations, prefix + ".length");
			if (len != null && len > 0.0) {
				props.put("length_ft", unit.toFeet(len));
			} else if (len != null) {
				violations.add(new Violation(prefix + ".length", "OUT_OF_RANGE", "length must be positive."));
			}
		}
		if (el.containsKey("scale") && el.get("scale") != null) {
			Double sc = optDouble(el, "scale", violations, prefix + ".scale");
			if (sc != null) {
				if (sc < 0.45 || sc > 2.5) {
					violations.add(
							new Violation(prefix + ".scale", "OUT_OF_RANGE", "scale must be between 0.45 and 2.5."));
				} else {
					props.put("scale", sc);
				}
			}
		}
		if (el.containsKey("rotate") && el.get("rotate") != null) {
			Double rot = optDouble(el, "rotate", violations, prefix + ".rotate");
			if (rot != null) {
				props.put("rotate", rot);
			}
		}
		if (el.containsKey("towers") && el.get("towers") != null) {
			props.put("towers", Boolean.TRUE.equals(optBool(el, "towers")));
		}
		if (el.containsKey("walled") && el.get("walled") != null) {
			props.put("walled", Boolean.TRUE.equals(optBool(el, "walled")));
		}
		if (el.containsKey("closed") && el.get("closed") != null) {
			props.put("closed", Boolean.TRUE.equals(optBool(el, "closed")));
		}
		if (el.containsKey("market_stalls") && el.get("market_stalls") != null) {
			props.put("market_stalls", Boolean.TRUE.equals(optBool(el, "market_stalls")));
		}
		if (el.containsKey("fountain") && el.get("fountain") != null) {
			props.put("fountain", Boolean.TRUE.equals(optBool(el, "fountain")));
		}
		if (el.containsKey("gardens") && el.get("gardens") != null) {
			props.put("gardens", Boolean.TRUE.equals(optBool(el, "gardens")));
		}
		if (el.containsKey("ships") && el.get("ships") != null) {
			props.put("ships", Boolean.TRUE.equals(optBool(el, "ships")));
		}
		for (String passthrough : List.of("walls", "faces", "material", "height", "legs", "dials")) {
			if (el.containsKey(passthrough) && el.get(passthrough) != null) {
				props.put(passthrough, el.get(passthrough));
			}
		}
	}

	private double[] parsePointToFeet(
		Object raw, Unit unit, ExtentFt extentFt, String path, List<Violation> violations) {
		if (!(raw instanceof List<?> pt) || pt.size() != 2 || !(pt.get(0) instanceof Number)
				|| !(pt.get(1) instanceof Number)) {
			violations.add(new Violation(path, "INVALID_POINT", "Point must be [x, y] with two finite numbers."));
			return null;
		}
		double ux = ((Number) pt.get(0)).doubleValue();
		double uy = ((Number) pt.get(1)).doubleValue();
		if (!Double.isFinite(ux) || !Double.isFinite(uy)) {
			violations.add(new Violation(path, "INVALID_POINT", "Point coordinates must be finite."));
			return null;
		}
		double xFt = unit.toFeet(ux);
		double yFt = unit.toFeet(uy);
		if (extentFt != null && !extentFt.contains(xFt, yFt, unit.toFeet(1e-4))) {
			double wU = CartoGeometry.roundUnit(unit.fromFeet(extentFt.width()));
			double hU = CartoGeometry.roundUnit(unit.fromFeet(extentFt.height()));
			String hint = buildExtentWidenHint(ux, uy, unit, extentFt);
			violations.add(new Violation(path, "OUTSIDE_EXTENT",
					"Extent is " + wU + " by " + hU + " " + unit.name() + "; point [" + CartoGeometry.roundUnit(ux)
							+ ", " + CartoGeometry.roundUnit(uy) + "] is outside. " + hint));
			return null;
		}
		return new double[] {xFt, yFt};
	}

	private static String buildExtentWidenHint(double ux, double uy, Unit unit, ExtentFt extentFt) {
		double w = CartoGeometry.roundUnit(unit.fromFeet(extentFt.west()));
		double e = CartoGeometry.roundUnit(unit.fromFeet(extentFt.east()));
		double s = CartoGeometry.roundUnit(unit.fromFeet(extentFt.south()));
		double n = CartoGeometry.roundUnit(unit.fromFeet(extentFt.north()));
		var parts = new ArrayList<String>();
		if (ux < w) {
			parts.add("west " + CartoGeometry.roundUnit(ux));
		}
		if (ux > e) {
			parts.add("east " + CartoGeometry.roundUnit(ux));
		}
		if (uy < s) {
			parts.add("south " + CartoGeometry.roundUnit(uy));
		}
		if (uy > n) {
			parts.add("north " + CartoGeometry.roundUnit(uy));
		}
		return "Widen the extent to " + String.join(", ", parts) + " or move the point.";
	}

	private List<List<Double>> parsePointListToFeet(
		Object raw, Unit unit, ExtentFt extentFt, int minPoints, String path, List<Violation> violations) {
		var out = new ArrayList<List<Double>>();
		if (!(raw instanceof List<?> list) || list.size() < minPoints) {
			violations.add(new Violation(path, "INVALID_GEOMETRY",
					"Expected a list of at least " + minPoints + " [x, y] points."));
			return out;
		}
		for (int i = 0; i < list.size(); i++) {
			double[] pt = parsePointToFeet(list.get(i), unit, extentFt, path + "[" + i + "]", violations);
			if (pt != null) {
				out.add(List.of(pt[0], pt[1]));
			}
		}
		return out;
	}

	private Map<String, Object> parseBoxToFeet(
		Object raw, Unit unit, ExtentFt extentFt, String path, List<Violation> violations) {
		var out = new LinkedHashMap<String, Object>();
		if (!(raw instanceof Map<?, ?> m)) {
			violations.add(new Violation(path, "INVALID_GEOMETRY",
					"Expected object {center: [x, y], size: [w, h], rotate?: deg}."));
			return out;
		}
		double[] center = parsePointToFeet(m.get("center"), unit, extentFt, path + ".center", violations);
		if (center != null) {
			out.put("center", List.of(center[0], center[1]));
		}
		Object sz = m.get("size");
		if (!(sz instanceof List<?> l) || l.size() != 2 || !(l.get(0) instanceof Number)
				|| !(l.get(1) instanceof Number)) {
			violations.add(new Violation(path + ".size", "INVALID_GEOMETRY",
					"size must be [width, height] with two positive numbers."));
		} else {
			double w = ((Number) l.get(0)).doubleValue();
			double h = ((Number) l.get(1)).doubleValue();
			if (!Double.isFinite(w) || !Double.isFinite(h) || w <= 0.0 || h <= 0.0) {
				violations.add(new Violation(path + ".size", "OUT_OF_RANGE", "size width and height must be > 0."));
			} else {
				out.put("size", List.of(unit.toFeet(w), unit.toFeet(h)));
			}
		}
		Object rot = m.get("rotate");
		if (rot != null) {
			if (rot instanceof Number n && Double.isFinite(n.doubleValue())) {
				out.put("rotate", n.doubleValue());
			} else {
				violations.add(new Violation(path + ".rotate", "INVALID_TYPE", "rotate must be a finite number."));
			}
		}
		return out;
	}

	private List<Map<String, Object>> parseFacts(Object raw, String prefix, List<Violation> violations) {
		var out = new ArrayList<Map<String, Object>>();
		if (raw == null) {
			return out;
		}
		if (!(raw instanceof List<?> list)) {
			violations.add(new Violation(prefix + ".facts", "INVALID_TYPE", "facts must be a list of fact objects."));
			return out;
		}
		for (int i = 0; i < list.size(); i++) {
			if (!(list.get(i) instanceof Map<?, ?> m)) {
				violations.add(new Violation(prefix + ".facts[" + i + "]", "INVALID_TYPE",
						"Each fact must be a JSON object."));
				continue;
			}
			var copy = new LinkedHashMap<String, Object>();
			for (var e : m.entrySet()) {
				copy.put(String.valueOf(e.getKey()), e.getValue());
			}
			out.add(copy);
		}
		return out;
	}

	private Map<String, Object> parseLabel(Object raw, Unit unit, String prefix, List<Violation> violations) {
		var out = new LinkedHashMap<String, Object>();
		if (raw == null) {
			return out;
		}
		if (!(raw instanceof Map<?, ?> m)) {
			violations.add(new Violation(prefix + ".label", "INVALID_TYPE", "label must be an object."));
			return out;
		}
		if (m.containsKey("show") && m.get("show") != null) {
			out.put("show", Boolean.TRUE.equals(m.get("show")));
		}
		if (m.containsKey("text") && m.get("text") != null) {
			out.put("text", String.valueOf(m.get("text")));
		}
		if (m.containsKey("rotate") && m.get("rotate") instanceof Number n && Double.isFinite(n.doubleValue())) {
			out.put("rotate", n.doubleValue());
		}
		if (m.containsKey("along") && m.get("along") instanceof Number n && Double.isFinite(n.doubleValue())) {
			out.put("along", Math.max(0.0, Math.min(1.0, n.doubleValue())));
		}
		if (m.containsKey("size") && m.get("size") instanceof Number n && Double.isFinite(n.doubleValue())) {
			double sz = n.doubleValue();
			if (sz >= 6.0 && sz <= 40.0) {
				out.put("size", sz);
			} else {
				violations.add(new Violation(prefix + ".label.size", "OUT_OF_RANGE",
						"label.size must be between 6 and 40 reference px."));
			}
		}
		if (m.containsKey("at") && m.get("at") != null) {
			double[] pt = parsePointToFeet(m.get("at"), unit, null, prefix + ".label.at", violations);
			if (pt != null) {
				out.put("at_ft", List.of(pt[0], pt[1]));
			}
		}
		return out;
	}

	// =========================================================================
	// Serialization Back to sheet.unit for GET
	// =========================================================================

	Map<String, Object> elementRowToPublicMap(Row row, Unit unit) {
		var m = new LinkedHashMap<String, Object>();
		m.put("key", row.str("element_key"));
		m.put("kind", row.str("kind"));
		if (!row.str("name").isBlank()) {
			m.put("name", row.str("name"));
		}
		if (row.str("short_name") != null && !row.str("short_name").isBlank()) {
			m.put("short_name", row.str("short_name"));
		}
		if (!row.isNull("location_id")) {
			m.put("location_ref", Ref.of(Ref.LOCATION, row.lng("location_id")));
		}
		if (!row.isNull("connection_id")) {
			m.put("connection_ref", Ref.of(Ref.CONNECTION, row.lng("connection_id")));
		}
		GeometryForm form = GeometryForm.valueOf(row.str("geometry_form"));
		Map<String, Object> geomFt = row.map("geometry_ft_json");
		writeGeometryToUnit(m, form, geomFt, unit);

		m.put("origin", row.str("origin"));
		List<String> sources = readStringList(row.str("sources_json"));
		if (!sources.isEmpty()) {
			m.put("sources", sources);
		}
		m.put("rank", row.intOr("rank", 3));
		m.put("visibility", row.str("visibility"));
		if (!row.isNull("population")) {
			m.put("population", row.intOr("population", 0));
		}
		List<Map<String, Object>> facts = readMapList(row.str("facts_json"));
		if (!facts.isEmpty()) {
			m.put("facts", facts);
		}
		Map<String, Object> label = row.map("label_json");
		if (!label.isEmpty()) {
			var pubLabel = new LinkedHashMap<String, Object>();
			for (var e : label.entrySet()) {
				if ("at_ft".equals(e.getKey()) && e.getValue() instanceof List<?> pt && pt.size() == 2) {
					pubLabel.put("at",
							List.of(CartoGeometry.roundUnit(unit.fromFeet(((Number) pt.get(0)).doubleValue())),
									CartoGeometry.roundUnit(unit.fromFeet(((Number) pt.get(1)).doubleValue()))));
				} else {
					pubLabel.put(e.getKey(), e.getValue());
				}
			}
			m.put("label", pubLabel);
		}
		Map<String, Object> props = row.map("properties_json");
		for (var e : props.entrySet()) {
			if ("land_has_ft".equals(e.getKey()) && e.getValue() instanceof List<?> pt && pt.size() == 2) {
				m.put("land_has", List.of(CartoGeometry.roundUnit(unit.fromFeet(((Number) pt.get(0)).doubleValue())),
						CartoGeometry.roundUnit(unit.fromFeet(((Number) pt.get(1)).doubleValue()))));
			} else if ("mouth_ft".equals(e.getKey()) && e.getValue() instanceof List<?> pt && pt.size() == 2) {
				m.put("mouth", List.of(CartoGeometry.roundUnit(unit.fromFeet(((Number) pt.get(0)).doubleValue())),
						CartoGeometry.roundUnit(unit.fromFeet(((Number) pt.get(1)).doubleValue()))));
			} else if ("clearing_ft".equals(e.getKey()) && e.getValue() instanceof Number n) {
				m.put("clearing", CartoGeometry.roundUnit(unit.fromFeet(n.doubleValue())));
			} else if ("width_ft".equals(e.getKey()) && e.getValue() instanceof Number n) {
				m.put("width", CartoGeometry.roundUnit(unit.fromFeet(n.doubleValue())));
			} else if ("length_ft".equals(e.getKey()) && e.getValue() instanceof Number n) {
				m.put("length", CartoGeometry.roundUnit(unit.fromFeet(n.doubleValue())));
			} else {
				m.put(e.getKey(), e.getValue());
			}
		}
		m.put("status", row.str("status"));
		if (!row.isNull("since_day")) {
			m.put("since", "Day " + row.intOr("since_day", 1));
		}
		if (!row.isNull("until_day")) {
			m.put("until", "Day " + row.intOr("until_day", 1));
		}
		if (!row.isNull("due_day")) {
			m.put("due", "Day " + row.intOr("due_day", 1));
		} else if (row.str("due_label") != null && !row.str("due_label").isBlank()) {
			m.put("due", row.str("due_label"));
		}
		if (row.str("due_label") != null && !row.str("due_label").isBlank()) {
			m.put("due_label", row.str("due_label"));
		}
		if (row.str("character_text") != null && !row.str("character_text").isBlank()) {
			m.put("character", row.str("character_text"));
		}
		List<String> accept = readStringList(row.str("accept_json"));
		if (!accept.isEmpty()) {
			m.put("accept", accept);
		}
		m.put("revision", row.lng("revision"));
		return m;
	}

	private static void writeGeometryToUnit(
		Map<String, Object> out, GeometryForm form, Map<String, Object> geomFt, Unit unit) {
		switch (form) {
		case AT -> out.put("at", pointFromFeet(geomFt.get("at"), unit));
		case PATH, OUTLINE -> out.put(form.field(), pointListFromFeet(geomFt.get(form.field()), unit));
		case VIA -> {
			var nodes = new ArrayList<Object>();
			if (geomFt.get("via") instanceof List<?> list) {
				for (Object item : list) {
					if (item instanceof String s) {
						nodes.add(s);
					} else {
						nodes.add(pointFromFeet(item, unit));
					}
				}
			}
			out.put("via", nodes);
		}
		case PASSES -> {
			out.put("passes", geomFt.getOrDefault("passes", List.of()));
			if (geomFt.containsKey("source")) {
				out.put("source", pointFromFeet(geomFt.get("source"), unit));
			}
			if (geomFt.containsKey("mouth")) {
				Object m = geomFt.get("mouth");
				out.put("mouth", m instanceof String ? m : pointFromFeet(m, unit));
			}
		}
		case BLOB, RECT -> out.put(form.field(), boxFromFeet(geomFt.get(form.field()), unit));
		case PARTS -> {
			var parts = new ArrayList<Map<String, Object>>();
			if (geomFt.get("parts") instanceof List<?> list) {
				for (Object item : list) {
					parts.add(boxFromFeet(item, unit));
				}
			}
			out.put("parts", parts);
		}
		}
		for (String mod : List.of("curve", "corners", "roughen")) {
			if (geomFt.containsKey(mod)) {
				out.put(mod, geomFt.get(mod));
			}
		}
	}

	private static List<Double> pointFromFeet(Object raw, Unit unit) {
		if (raw instanceof List<?> pt && pt.size() == 2 && pt.get(0) instanceof Number x
				&& pt.get(1) instanceof Number y) {
			return List.of(CartoGeometry.roundUnit(unit.fromFeet(x.doubleValue())),
					CartoGeometry.roundUnit(unit.fromFeet(y.doubleValue())));
		}
		return List.of(0.0, 0.0);
	}

	private static List<List<Double>> pointListFromFeet(Object raw, Unit unit) {
		var out = new ArrayList<List<Double>>();
		if (raw instanceof List<?> list) {
			for (Object item : list) {
				out.add(pointFromFeet(item, unit));
			}
		}
		return out;
	}

	private static Map<String, Object> boxFromFeet(Object raw, Unit unit) {
		var out = new LinkedHashMap<String, Object>();
		if (raw instanceof Map<?, ?> m) {
			out.put("center", pointFromFeet(m.get("center"), unit));
			out.put("size", pointFromFeet(m.get("size"), unit));
			if (m.containsKey("rotate")) {
				out.put("rotate", m.get("rotate"));
			}
		}
		return out;
	}

	// =========================================================================
	// Shared DB / Window / Budget Helpers
	// =========================================================================

	Row requireSheet(Tx tx, long campaignId, String sheetRef) {
		long sheetId = Ref.id(sheetRef, Ref.SHEET);
		Row sheet = tx.find("world_sheet", sheetId).orElseThrow(() -> RpgException.notFound("Sheet " + sheetRef));
		if (sheet.lng("campaign_id") != campaignId) {
			throw RpgException.invalidArgument(sheetRef + " belongs to another campaign.");
		}
		return sheet;
	}

	static ExtentFt readExtentFt(Row sheet) {
		Map<String, Object> m = sheet.map("extent_ft_json");
		return new ExtentFt(((Number) m.get("west")).doubleValue(), ((Number) m.get("east")).doubleValue(),
				((Number) m.get("south")).doubleValue(), ((Number) m.get("north")).doubleValue());
	}

	private static ExtentFt parseExtent(Object raw, Unit unit, List<Violation> violations, String path) {
		if (!(raw instanceof Map<?, ?> m)) {
			violations.add(new Violation(path, "REQUIRED",
					path + " must be {west, east, south, north} in " + unit.name() + "."));
			return null;
		}
		Double w = num(m.get("west"));
		Double e = num(m.get("east"));
		Double s = num(m.get("south"));
		Double n = num(m.get("north"));
		if (w == null || e == null || s == null || n == null) {
			violations.add(new Violation(path, "INVALID_EXTENT",
					path + " requires finite numbers for west, east, south and north."));
			return null;
		}
		if (w >= e) {
			violations
					.add(new Violation(path, "INVALID_EXTENT", "extent.west (" + w + ") must be < east (" + e + ")."));
			return null;
		}
		if (s >= n) {
			violations.add(
					new Violation(path, "INVALID_EXTENT", "extent.south (" + s + ") must be < north (" + n + ")."));
			return null;
		}
		return new ExtentFt(unit.toFeet(w), unit.toFeet(e), unit.toFeet(s), unit.toFeet(n));
	}

	private static Map<String, Object> parseTitle(Object raw, String defaultText, List<Violation> violations) {
		var out = new LinkedHashMap<String, Object>();
		if (raw == null) {
			out.put("text", defaultText);
			out.put("position", "AUTO");
			return out;
		}
		if (raw instanceof String s) {
			out.put("text", s);
			out.put("position", "AUTO");
			return out;
		}
		if (!(raw instanceof Map<?, ?> m)) {
			violations.add(
					new Violation("title", "INVALID_TYPE", "title must be a string or {text, subtitle?, position?}."));
			return out;
		}
		String text = m.get("text") instanceof String s ? s : defaultText;
		out.put("text", text == null ? "" : text);
		if (m.get("subtitle") instanceof String sub && !sub.isBlank()) {
			out.put("subtitle", sub);
		}
		String pos = CartoSchema.validatePosition(m.get("position"), "AUTO", false, violations, "title.position");
		out.put("position", pos);
		return out;
	}

	private static Map<String, Object> parseStyle(Object raw, List<Violation> violations) {
		var out = new LinkedHashMap<String, Object>();
		if (raw == null) {
			return out;
		}
		if (!(raw instanceof Map<?, ?> m)) {
			violations.add(new Violation("style", "INVALID_TYPE", "style must be an object."));
			return out;
		}
		for (String k : List.of("palette", "markers", "label_mode")) {
			if (m.get(k) != null) {
				out.put(k, String.valueOf(m.get(k)).trim().toUpperCase(Locale.ROOT));
			}
		}
		return out;
	}

	private void ensureNoOtherLiveSheet(Tx tx, long cid, long locationId, String scale, long selfId) {
		Optional<Row> other = tx.queryOne(
				"SELECT id FROM world_sheet WHERE campaign_id = ? AND location_id = ? AND scale = ? AND status = 'LIVE' AND id <> ?",
				cid, locationId, scale, selfId);
		if (other.isPresent()) {
			String existingRef = Ref.of(Ref.SHEET, other.get().id());
			throw RpgException.conflict("Location " + Ref.of(Ref.LOCATION, locationId) + " already has a LIVE " + scale
					+ " sheet (" + existingRef + "); set " + existingRef + " to DRAFT first or update it directly.");
		}
	}

	private Row loadCampaignLocation(Tx tx, long cid, String ref, List<Violation> violations, String path) {
		try {
			long id = Ref.id(ref, Ref.LOCATION);
			Optional<Row> r = tx.find("location", id);
			if (r.isEmpty() || r.get().lng("campaign_id") != cid) {
				violations
						.add(new Violation(path, "NOT_FOUND", "Location " + ref + " was not found in this campaign."));
				return null;
			}
			return r.get();
		} catch (RpgException e) {
			violations.add(new Violation(path, "INVALID_REF", e.getMessage()));
			return null;
		}
	}

	private Row loadCampaignConnection(Tx tx, long cid, String ref, List<Violation> violations, String path) {
		try {
			long id = Ref.id(ref, Ref.CONNECTION);
			Optional<Row> r = tx.find("location_connection", id);
			if (r.isEmpty() || r.get().lng("campaign_id") != cid) {
				violations.add(
						new Violation(path, "NOT_FOUND", "Connection " + ref + " was not found in this campaign."));
				return null;
			}
			return r.get();
		} catch (RpgException e) {
			violations.add(new Violation(path, "INVALID_REF", e.getMessage()));
			return null;
		}
	}

	private Map<String, Object> listSheets(Tx tx, long cid) {
		List<Row> rows = tx.query("SELECT * FROM world_sheet WHERE campaign_id = ? ORDER BY id", cid);
		var list = new ArrayList<Map<String, Object>>(rows.size());
		List<Row> countryRows = new ArrayList<>();
		for (Row r : rows) {
			list.add(sheetSummary(r));
			if ("COUNTRY".equals(r.str("scale"))) {
				countryRows.add(r);
			}
		}
		var out = new LinkedHashMap<String, Object>();
		out.put("sheets", list);
		if (!countryRows.isEmpty()) {
			List<WorldTileOverview.TilePlacement> tiles = WorldTileOverview.resolveTilePlacements(tx, cid, countryRows);
			Unit u = Unit.valueOf(countryRows.get(0).str("unit"));
			var tileMaps = new ArrayList<Map<String, Object>>(tiles.size());
			for (WorldTileOverview.TilePlacement tp : tiles) {
				var tm = new LinkedHashMap<String, Object>();
				tm.put("sheet", tp.sheetRef());
				tm.put("title", tp.title());
				tm.put("status", tp.status());
				tm.put("world_extent", tp.worldExtentFt().toUnitMap(u));
				Map<String, Object> st = tp.sheet().map("style_json");
				if (st.get("adjacent_to") != null) {
					tm.put("adjacent_to", st.get("adjacent_to"));
				}
				tileMaps.add(tm);
			}
			out.put("world_tiles", tileMaps);
			if (tiles.size() >= 2) {
				out.put("overview_render_hint",
						"Call render_map with map: 'world' (or world_map:DESCRIBE with sheet: 'world') for a stitched overview across all regional world tiles.");
			}
		}
		return out;
	}

	static Map<String, Object> sheetSummary(Row sheet) {
		Unit unit = Unit.valueOf(sheet.str("unit"));
		ExtentFt extentFt = readExtentFt(sheet);
		var m = new LinkedHashMap<String, Object>();
		m.put("sheet", Ref.of(Ref.SHEET, sheet.id()));
		m.put("location_ref", Ref.of(Ref.LOCATION, sheet.lng("location_id")));
		m.put("scale", sheet.str("scale"));
		m.put("unit", unit.name());
		m.put("origin", !sheet.isNull("origin_location_id") ? Ref.of(Ref.LOCATION, sheet.lng("origin_location_id"))
				: sheet.str("origin_name"));
		m.put("extent", extentFt.toUnitMap(unit));
		Map<String, Object> style = sheet.map("style_json");
		if (style.get("adjacent_to") != null) {
			m.put("adjacent_to", style.get("adjacent_to"));
		}
		m.put("title", sheet.map("title_json"));
		m.put("compass", sheet.str("compass"));
		m.put("scale_bar", sheet.str("scale_bar"));
		m.put("status", sheet.str("status"));
		m.put("revision", sheet.lng("revision"));
		return m;
	}

	private Map<String, Object> sheetAck(Row sheet, Row campaign, boolean created) {
		var out = new LinkedHashMap<String, Object>(sheetSummary(sheet));
		out.put("created", created);
		out.put("meta", compactMeta(campaign));
		return enforceMutationBudget(out);
	}

	private static Map<String, Object> compactMeta(Row campaign) {
		var m = new LinkedHashMap<String, Object>();
		m.put("campaign", Ref.of(Ref.CAMPAIGN, campaign.id()));
		m.put("harness_state", campaign.str("harness_state"));
		m.put("campaign_revision", campaign.lng("revision"));
		return m;
	}

	private static Map<String, Object> enforceMutationBudget(Map<String, Object> reply) {
		String encoded = Json.write(reply);
		if (encoded.length() <= CartoSchema.MAX_MUTATION_REPLY_CHARS) {
			return reply;
		}
		var trimmed = new LinkedHashMap<>(reply);
		if (trimmed.get("findings") instanceof List<?> findings
				&& findings.size() > CartoSchema.MAX_MUTATION_FINDINGS) {
			int extra = findings.size() - CartoSchema.MAX_MUTATION_FINDINGS;
			trimmed.put("findings", new ArrayList<>(findings.subList(0, CartoSchema.MAX_MUTATION_FINDINGS)));
			trimmed.put("remaining_findings", extra);
		}
		if (Json.write(trimmed).length() <= CartoSchema.MAX_MUTATION_REPLY_CHARS) {
			return trimmed;
		}
		trimmed.remove("removed_keys");
		if (trimmed.get("derived") instanceof Map<?, ?> d && d.size() > 6) {
			trimmed.put("derived_count", d.size());
			trimmed.remove("derived");
		}
		if (Json.write(trimmed).length() <= CartoSchema.MAX_MUTATION_REPLY_CHARS) {
			return trimmed;
		}
		if (trimmed.get("findings") instanceof List<?> findings && !findings.isEmpty()) {
			int total = findings.size() + (trimmed.get("remaining_findings") instanceof Number n ? n.intValue() : 0);
			trimmed.put("findings", List.of());
			trimmed.put("remaining_findings", total);
		}
		return trimmed;
	}

	private static boolean allowsLinearEdgeBleed(String kind, GeometryForm form) {
		if (form != GeometryForm.PATH && form != GeometryForm.VIA && form != GeometryForm.PASSES) {
			return false;
		}
		return List.of("RIVER", "STREAM", "ROAD", "TRACK", "COAST", "BORDER", "SEA_LANE").contains(kind);
	}

	private static ExtentFt bleedExtent(ExtentFt ext, double fraction) {
		double dx = ext.width() * fraction;
		double dy = ext.height() * fraction;
		return new ExtentFt(ext.west() - dx, ext.east() + dx, ext.south() - dy, ext.north() + dy);
	}

	private static boolean looksLikeDayString(String s) {
		String t = s.trim();
		if (t.toLowerCase(Locale.ROOT).startsWith("day")) {
			String rest = t.substring(3).trim();
			return !rest.isEmpty() && Character.isDigit(rest.charAt(0));
		}
		return !t.isEmpty() && (Character.isDigit(t.charAt(0)) || (t.charAt(0) == '-' && t.length() > 1));
	}

	static boolean isInProgressStatus(String status) {
		return "PLANNED".equals(status) || "FOOTINGS".equals(status) || "BUILDING".equals(status);
	}

	private static long currentClockSeq(Tx tx, long cid) {
		return tx.queryOne("SELECT seq FROM game_clock WHERE campaign_id = ?", cid).map(r -> r.lng("seq")).orElse(0L);
	}

	private static void closeOpenHistoryIntervalInTx(Tx tx, long cid, long sheetId, Row existing, int transitionDay) {
		String key = existing.str("element_key");
		Optional<Row> prev = tx.queryOne(
				"SELECT * FROM world_element_history WHERE sheet_id = ? AND element_key = ? "
						+ "AND change_kind IN ('CREATED','STATUS','POPULATION','GONE') ORDER BY id DESC LIMIT 1",
				sheetId, key);
		if (prev.isPresent()) {
			if (prev.get().isNull("until_day")) {
				tx.update("world_element_history", prev.get().id(), singletonMap("until_day", transitionDay));
			}
		} else {
			Map<String, Object> prevProps = existing.map("properties_json");
			String prevRep = prevProps.get("replaces") instanceof String s ? s : null;
			String prevExt = prevProps.get("extends") instanceof String s ? s : null;
			Integer prevSince = existing.integer("since_day");
			recordHistoryInTx(tx, cid, sheetId, key, "CREATED", existing.str("status"), existing.integer("population"),
					prevSince, transitionDay, existing.integer("due_day"), existing.str("due_label"), prevRep, prevExt,
					prevSince != null ? prevSince : 1, 0L);
		}
	}

	private static void syncOpenHistoryDatesInTx(
		Tx tx, long sheetId, String elementKey, Integer sinceDay, Integer untilDay, Integer dueDay, String dueLabel) {
		Optional<Row> prev = tx.queryOne(
				"SELECT * FROM world_element_history WHERE sheet_id = ? AND element_key = ? "
						+ "AND change_kind IN ('CREATED','STATUS','POPULATION','GONE') ORDER BY id DESC LIMIT 1",
				sheetId, elementKey);
		if (prev.isPresent()) {
			var upd = new LinkedHashMap<String, Object>();
			upd.put("since_day", sinceDay);
			upd.put("until_day", untilDay);
			upd.put("due_day", dueDay);
			upd.put("due_label", dueLabel);
			tx.update("world_element_history", prev.get().id(), upd);
		}
	}

	private static boolean hasElementChanges(Row existing, Map<String, Object> cols) {
		for (String col : List.of("kind", "name", "short_name", "geometry_form", "geometry_ft_json", "location_id",
				"connection_id", "origin", "sources_json", "rank", "visibility", "facts_json", "label_json",
				"properties_json", "since_day", "until_day", "due_day", "due_label", "character_text", "accept_json")) {
			Object oldVal = existing.get(col);
			Object newVal = cols.get(col);
			if (oldVal instanceof Number o && newVal instanceof Number n) {
				if (o.longValue() != n.longValue()) {
					return true;
				}
			} else if (oldVal == null ? newVal != null : !oldVal.equals(newVal)) {
				return true;
			}
		}
		return false;
	}

	private static void recordHistoryInTx(
		Tx tx, long cid, long sheetId, String elementKey, String changeKind, String status, Integer population,
		Integer sinceDay, Integer untilDay, Integer dueDay, String dueLabel, String replacesKey, String extendsKey,
		int recordedDay, long recordedSeq) {
		var h = new LinkedHashMap<String, Object>();
		h.put("campaign_id", cid);
		h.put("sheet_id", sheetId);
		h.put("element_key", elementKey);
		h.put("change_kind", changeKind);
		h.put("status", status);
		h.put("population", population);
		h.put("since_day", sinceDay);
		h.put("until_day", untilDay);
		h.put("due_day", dueDay);
		h.put("due_label", dueLabel);
		h.put("replaces_key", replacesKey);
		h.put("extends_key", extendsKey);
		h.put("recorded_day", recordedDay);
		h.put("recorded_seq", recordedSeq);
		tx.insert("world_element_history", h);
	}

	private static boolean elementIntersectsWindow(Row row, ExtentFt win) {
		Map<String, Object> geom = row.map("geometry_ft_json");
		List<double[]> pts = new ArrayList<>();
		collectRawPoints(geom, pts);
		if (pts.isEmpty()) {
			return true; // symbolic via/passes element without raw points stays visible
		}
		double minX = Double.POSITIVE_INFINITY;
		double minY = Double.POSITIVE_INFINITY;
		double maxX = Double.NEGATIVE_INFINITY;
		double maxY = Double.NEGATIVE_INFINITY;
		for (double[] p : pts) {
			minX = Math.min(minX, p[0]);
			minY = Math.min(minY, p[1]);
			maxX = Math.max(maxX, p[0]);
			maxY = Math.max(maxY, p[1]);
		}
		return maxX >= win.west() && minX <= win.east() && maxY >= win.south() && minY <= win.north();
	}

	private static void collectRawPoints(Object obj, List<double[]> out) {
		if (obj instanceof Map<?, ?> m) {
			if (m.containsKey("center") && m.get("center") instanceof List<?> c && c.size() == 2
					&& c.get(0) instanceof Number cx && c.get(1) instanceof Number cy
					&& m.get("size") instanceof List<?> s && s.size() == 2 && s.get(0) instanceof Number sw
					&& s.get(1) instanceof Number sh) {
				double hw = sw.doubleValue() * 0.5;
				double hh = sh.doubleValue() * 0.5;
				out.add(new double[] {cx.doubleValue() - hw, cy.doubleValue() - hh});
				out.add(new double[] {cx.doubleValue() + hw, cy.doubleValue() + hh});
				return;
			}
			for (Object v : m.values()) {
				collectRawPoints(v, out);
			}
		} else if (obj instanceof List<?> list) {
			if (list.size() == 2 && list.get(0) instanceof Number x && list.get(1) instanceof Number y) {
				out.add(new double[] {x.doubleValue(), y.doubleValue()});
			} else {
				for (Object item : list) {
					collectRawPoints(item, out);
				}
			}
		}
	}

	static Integer parseDay(Object raw, List<Violation> violations, String path) {
		if (raw == null) {
			return null;
		}
		if (raw instanceof Number n) {
			int d = n.intValue();
			if (d < 1) {
				violations.add(new Violation(path, "INVALID_DAY", "Day number must be >= 1."));
				return null;
			}
			return d;
		}
		if (raw instanceof String s) {
			String t = s.trim();
			if (t.isEmpty()) {
				return null;
			}
			try {
				if (t.toLowerCase(Locale.ROOT).startsWith("day")) {
					String rest = t.substring(3).trim();
					int comma = rest.indexOf(',');
					if (comma >= 0) {
						rest = rest.substring(0, comma).trim();
					}
					int d = Integer.parseInt(rest);
					if (d < 1) {
						violations.add(new Violation(path, "INVALID_DAY", "Day number must be >= 1."));
						return null;
					}
					return d;
				}
				int d = Integer.parseInt(t);
				if (d < 1) {
					violations.add(new Violation(path, "INVALID_DAY", "Day number must be >= 1."));
					return null;
				}
				return d;
			} catch (NumberFormatException e) {
				violations.add(new Violation(path, "INVALID_DAY",
						"Expected an integer day or 'Day N' / 'Day N, HH:MM'; got '" + s + "'."));
				return null;
			}
		}
		violations.add(new Violation(path, "INVALID_DAY", "Expected an integer day or 'Day N'."));
		return null;
	}

	private static int parseCursor(String cursor) {
		if (cursor == null || cursor.isBlank()) {
			return 0;
		}
		try {
			int v = Integer.parseInt(cursor.trim());
			if (v < 0) {
				throw RpgException.invalidArgument("Invalid cursor '" + cursor + "'.");
			}
			return v;
		} catch (NumberFormatException e) {
			throw RpgException.invalidArgument("Invalid cursor '" + cursor + "'.");
		}
	}

	private static Map<String, Object> singletonMap(String k, Object v) {
		var m = new LinkedHashMap<String, Object>();
		m.put(k, v);
		return m;
	}

	private static String str(Map<String, Object> m, String key) {
		Object v = m.get(key);
		return v instanceof String s ? s : null;
	}

	private static Double num(Object v) {
		if (v instanceof Number n && Double.isFinite(n.doubleValue())) {
			return n.doubleValue();
		}
		return null;
	}

	private static Double optDouble(Map<String, Object> m, String key, List<Violation> violations, String path) {
		Object v = m.get(key);
		if (v == null) {
			return null;
		}
		if (v instanceof Number n && Double.isFinite(n.doubleValue())) {
			return n.doubleValue();
		}
		violations.add(new Violation(path, "INVALID_TYPE", key + " must be a finite number."));
		return null;
	}

	private static Integer optInt(Map<String, Object> m, String key, List<Violation> violations, String path) {
		Object v = m.get(key);
		if (v == null) {
			return null;
		}
		if (v instanceof Number n) {
			double d = n.doubleValue();
			if (Double.isFinite(d) && d == Math.rint(d)) {
				return (int) d;
			}
		}
		violations.add(new Violation(path, "INVALID_TYPE", key + " must be an integer."));
		return null;
	}

	private static Long optLong(Map<String, Object> m, String key) {
		Object v = m.get(key);
		return v instanceof Number n ? n.longValue() : null;
	}

	private static Boolean optBool(Map<String, Object> m, String key) {
		Object v = m.get(key);
		return v instanceof Boolean b ? b : null;
	}

	private static Map<String, Object> optMap(Map<String, Object> m, String key) {
		Object v = m.get(key);
		if (!(v instanceof Map<?, ?> raw)) {
			return null;
		}
		var out = new LinkedHashMap<String, Object>();
		for (var e : raw.entrySet()) {
			out.put(String.valueOf(e.getKey()), e.getValue());
		}
		return out;
	}

	private static List<String> optStringList(Map<String, Object> m, String key) {
		Object v = m.get(key);
		if (!(v instanceof List<?> list)) {
			return null;
		}
		var out = new ArrayList<String>(list.size());
		for (Object item : list) {
			if (item != null) {
				out.add(String.valueOf(item));
			}
		}
		return out;
	}

	private static List<String> reqStringList(Map<String, Object> m, String key) {
		List<String> list = optStringList(m, key);
		if (list == null) {
			throw RpgException.validation(List.of(new Violation(key, "REQUIRED", key + " must be a list of strings.")));
		}
		return list;
	}

	private static List<Map<String, Object>> reqMapList(Map<String, Object> m, String key) {
		Object v = m.get(key);
		if (!(v instanceof List<?> list)) {
			throw RpgException.validation(List.of(new Violation(key, "REQUIRED", key + " must be a list of objects.")));
		}
		var out = new ArrayList<Map<String, Object>>(list.size());
		for (int i = 0; i < list.size(); i++) {
			if (!(list.get(i) instanceof Map<?, ?> raw)) {
				throw RpgException.validation(List
						.of(new Violation(key + "[" + i + "]", "INVALID_TYPE", "Each element must be a JSON object.")));
			}
			var copy = new LinkedHashMap<String, Object>();
			for (var e : raw.entrySet()) {
				copy.put(String.valueOf(e.getKey()), e.getValue());
			}
			out.add(copy);
		}
		return out;
	}

	private static List<String> readStringList(String json) {
		if (json == null || json.isBlank()) {
			return List.of();
		}
		List<Object> raw = Json.readList(json);
		var out = new ArrayList<String>(raw.size());
		for (Object o : raw) {
			if (o != null) {
				out.add(String.valueOf(o));
			}
		}
		return out;
	}

	private static List<Map<String, Object>> readMapList(String json) {
		if (json == null || json.isBlank()) {
			return List.of();
		}
		List<Object> raw = Json.readList(json);
		var out = new ArrayList<Map<String, Object>>(raw.size());
		for (Object o : raw) {
			if (o instanceof Map<?, ?> m) {
				var copy = new LinkedHashMap<String, Object>();
				for (var e : m.entrySet()) {
					copy.put(String.valueOf(e.getKey()), e.getValue());
				}
				out.add(copy);
			}
		}
		return out;
	}
}
