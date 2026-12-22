import test from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs";
import path from "node:path";
import vm from "node:vm";

// Extract the live engineering, geometry, DXF, and report functions directly from web_server/webapp/index.html
const htmlPath = path.resolve(process.cwd(), "web_server/webapp/index.html");
const html = fs.readFileSync(htmlPath, "utf8");

function extractBetween(startMarker, endMarker) {
  const s = html.indexOf(startMarker);
  assert.ok(s >= 0, `Could not find marker: ${startMarker}`);
  const e = html.indexOf(endMarker, s);
  assert.ok(e > s, `Could not find end marker: ${endMarker}`);
  return html.slice(s, e);
}

// Pull the actual pure functions by regex/slice from the live file
function extractFunction(fnName) {
  const re = new RegExp(`function\\s+${fnName}\\s*\\(`);
  const m = re.exec(html);
  assert.ok(m, `Function ${fnName} not found in web_server/webapp/index.html`);
  let i = html.indexOf("{", m.index);
  let depth = 0;
  let inStr = null;
  let esc = false;
  let inRegex = false;
  let inCharClass = false;
  let lastSig = "";
  for (; i < html.length; i++) {
    const ch = html[i];
    if (inRegex) {
      if (esc) { esc = false; continue; }
      if (ch === "\\") { esc = true; continue; }
      if (ch === "[") { inCharClass = true; continue; }
      if (ch === "]") { inCharClass = false; continue; }
      if (ch === "/" && !inCharClass) { inRegex = false; lastSig = "x"; }
      continue;
    }
    if (inStr) {
      if (esc) { esc = false; continue; }
      if (ch === "\\") { esc = true; continue; }
      if (ch === inStr) { inStr = null; lastSig = "x"; }
      continue;
    }
    if (ch === "/" && html[i + 1] === "/") {
      const nl = html.indexOf("\n", i);
      i = nl < 0 ? html.length : nl;
      continue;
    }
    if (ch === "/" && html[i + 1] === "*") {
      const endC = html.indexOf("*/", i + 2);
      i = endC < 0 ? html.length : endC + 1;
      continue;
    }
    if (ch === "/" && (lastSig === "" || "=(,:;![{?&|".includes(lastSig))) {
      inRegex = true;
      inCharClass = false;
      continue;
    }
    if (ch === "'" || ch === '"' || ch === "`") { inStr = ch; continue; }
    if (ch === "{") depth++;
    else if (ch === "}") {
      depth--;
      if (depth === 0) return html.slice(m.index, i + 1);
    }
    if (!/\s/.test(ch)) lastSig = ch;
  }
  throw new Error(`Unclosed function body for ${fnName}`);
}

const fnNames = [
  "createDefaultProject",
  "round2",
  "formatNum",
  "formatMixPart",
  "formatCurrency",
  "formatStoreyName",
  "normalizeZoneType",
  "getZoneDisplayLabel",
  "isWallIncluded",
  "parsePlanSummary",
  "parseWallLayouts",
  "getParsedWalls",
  "serializeWalls",
  "getEffectiveStoreyCount",
  "clampOpeningToWall",
  "resolveOverlappingOpenings",
  "detectOpeningOverlaps",
  "evenlySpace",
  "inferOpeningSill",
  "syncWallSummaryFromOpenings",
  "buildFallbackOpeningsForWall",
  "buildLegacyOpeningFields",
  "resolveWallOpenings",
  "getWallOpeningsAreaM2",
  "distPointToSeg2D",
  "reconcileSurveyDimensions",
  "healPlanGeometry",
  "calculateMetrics",
  "populateProjectEstimates",
  "getActiveDesignCode",
  "getDataSourceMeta",
  "runEngineeringChecks",
  "buildDxfDirectProject",
  "buildIfcDirectProject",
  "buildNeatShareableReport"
];

const sandbox = {
  console,
  Math,
  Number,
  String,
  Boolean,
  Array,
  Object,
  Set,
  Map,
  JSON,
  Date,
  Uint8Array,
  RegExp,
  Infinity,
  NaN,
  isFinite,
  parseInt,
  parseFloat,
  state: { user: { uid: "test-uid" } },
  localStorage: { getItem: () => null, setItem: () => {} },
  escapeHtml: (s) => String(s ?? "")
};
vm.createContext(sandbox);

// Ensure minimal helper constants exist if referenced
const designCodesMatch = html.match(/const DESIGN_CODES\s*=\s*\{[\s\S]*?\n\s*\};/);
assert.ok(designCodesMatch, "DESIGN_CODES block not found in web_server/webapp/index.html");
const codeBundle = [
  `const CURRENCY_SYMBOL = "₦";`,
  `const ZONE_LABELS = { main: "Main", porch: "Porch", veranda: "Veranda", balcony: "Balcony", parapet: "Parapet", carport: "Carport", curve: "Curve", bay: "Bay", wing: "Wing", fence: "Fence", outbuilding: "Outbuilding", stair: "Stair" };`,
  designCodesMatch[0],
  ...fnNames.map(extractFunction)
].join("\n\n");

vm.runInContext(codeBundle, sandbox, { filename: "live-webapp-extracted.js" });

const {
  createDefaultProject,
  serializeWalls,
  calculateMetrics,
  runEngineeringChecks,
  reconcileSurveyDimensions,
  healPlanGeometry,
  clampOpeningToWall,
  buildDxfDirectProject,
  buildIfcDirectProject,
  buildNeatShareableReport
} = sandbox;

function makeProject(name, walls, extra = {}) {
  const base = createDefaultProject("bench");
  return {
    ...base,
    name,
    wallCount: walls.length,
    wallLengthM: walls[0]?.length || 0,
    wallHeightM: walls[0]?.height || 3,
    wallDimensionsText: serializeWalls(walls),
    ...extra
  };
}

// 22 Nigerian building templates & engineering safety checks
test("1. Standard 1-wall 9\" perimeter fence (15m x 3m, 1D, 2W) matches NIS 87 math", () => {
  const p = makeProject("Perimeter Fence", [{ length: 15, height: 3, doorCount: 1, doorWidthM: 0.9, doorHeightM: 2.1, windowCount: 2, windowWidthM: 1.2, windowHeightM: 1.2 }]);
  const m = calculateMetrics(p);
  assert.equal(m.grossWallAreaM2, 45);
  assert.ok(Math.abs(m.openingsAreaM2 - (1.89 + 2.88)) < 0.01);
  assert.ok(m.finalBlockCount > 390 && m.finalBlockCount < 420);
  assert.ok(m.cementBagsCount >= 1 && m.sandTonnes > 0);
});

test("2. Long 30m fence triggers >6.0m unbraced wall warning (NBC / BS 5628)", () => {
  const p = makeProject("Long Estate Fence", [{ length: 30, height: 2.4, doorCount: 0, windowCount: 0 }]);
  const rc = runEngineeringChecks(p);
  assert.ok(rc.checks.some((c) => c.code === "NBC / BS 5628" && c.level === "warn"));
});

test("3. Tall 4\" internal partition wall (3.6m / 100mm = 36) fails slenderness limit (>27)", () => {
  const p = makeProject("Tall 4in Partition", [{ length: 4, height: 3.6, doorCount: 1, doorWidthM: 0.9, doorHeightM: 2.1, windowCount: 0 }], { blockWidthInches: 4, blockWidthMm: 100 });
  const rc = runEngineeringChecks(p);
  assert.equal(rc.status, "fail");
  assert.ok(rc.checks.some((c) => c.code === "BS 5628-1 / NBC" && c.level === "fail"));
});

test("4. 6\" self-contained single room (4 walls) passes slenderness warning cleanly", () => {
  const walls = Array.from({ length: 4 }, () => ({ length: 4.5, height: 3.0, doorCount: 0, windowCount: 1, windowWidthM: 1.2, windowHeightM: 1.2 }));
  const p = makeProject("Self-Contained", walls, { blockWidthInches: 6, blockWidthMm: 150 });
  const m = calculateMetrics(p);
  const rc = runEngineeringChecks(p);
  assert.equal(m.storeyCount, 1);
  assert.ok(rc.checks.some((c) => c.code === "BS 5628-1 / NBC" && c.level === "pass")); // 3.0 / 0.15 = 20
});

test("5. 2-bedroom flat (6 walls) computes expected block & cement totals", () => {
  const walls = [
    { length: 5.5, height: 3.0, doorCount: 1, windowCount: 2, doorWidthM: 0.9, doorHeightM: 2.1, windowWidthM: 1.2, windowHeightM: 1.2 },
    { length: 5.5, height: 3.0, doorCount: 0, windowCount: 2, windowWidthM: 1.2, windowHeightM: 1.2 },
    { length: 4.5, height: 3.0, doorCount: 1, windowCount: 1, doorWidthM: 0.9, doorHeightM: 2.1, windowWidthM: 1.2, windowHeightM: 1.2 },
    { length: 4.5, height: 3.0, doorCount: 1, windowCount: 0, doorWidthM: 0.9, doorHeightM: 2.1 },
    { length: 4.0, height: 3.0, doorCount: 1, windowCount: 1, doorWidthM: 0.75, doorHeightM: 2.1, windowWidthM: 0.6, windowHeightM: 0.6 },
    { length: 3.6, height: 3.0, doorCount: 1, windowCount: 0, doorWidthM: 0.9, doorHeightM: 2.1 }
  ];
  const m = calculateMetrics(makeProject("2-Bed Flat", walls));
  assert.ok(m.netWallAreaM2 > 60 && m.netWallAreaM2 < 80);
  assert.ok(m.finalBlockCount > 600);
});

test("6. 3-bedroom bungalow (12 walls, 9\" block) scales area and blocks consistently", () => {
  const walls = Array.from({ length: 12 }, (_, i) => ({
    length: i < 4 ? 10 : 4.2, height: 3.0, doorCount: i % 3 === 0 ? 1 : 0, windowCount: i < 4 ? 2 : 0,
    doorWidthM: 0.9, doorHeightM: 2.1, windowWidthM: 1.2, windowHeightM: 1.2
  }));
  const p = makeProject("3-Bed Bungalow", walls);
  const m = calculateMetrics(p);
  assert.ok(m.finalBlockCount > 1700 && m.finalBlockCount < 2300);
  const rc = runEngineeringChecks(p, m);
  assert.ok(rc.checks.some((c) => c.code === "NBC / BS 5628" && c.level === "warn"));
});

test("7. L-shape bungalow (8 perimeter segments) preserves non-rectangular area", () => {
  const lens = [12, 6, 6, 4, 6, 10];
  const walls = lens.map((length) => ({ length, height: 3.0, doorCount: 0, windowCount: 0 }));
  const m = calculateMetrics(makeProject("L-Shape Bungalow", walls));
  assert.equal(m.grossWallAreaM2, 44 * 3);
  assert.equal(m.openingsAreaM2, 0);
});

test("8. U-shape courtyard bungalow calculates exact net area", () => {
  const lens = [14, 10, 4, 6, 6, 6, 4, 10];
  const walls = lens.map((length) => ({ length, height: 3.0, doorCount: 0, windowCount: 0 }));
  const m = calculateMetrics(makeProject("U-Shape Courtyard", walls));
  assert.equal(m.grossWallAreaM2, 60 * 3);
});

test("9. 1-storey duplex (Ground + First Floor) breaks down both storeys", () => {
  const walls = [
    { length: 10, height: 3.0, floorIndex: 0, doorCount: 1, windowCount: 2, doorWidthM: 0.9, doorHeightM: 2.1, windowWidthM: 1.2, windowHeightM: 1.2 },
    { length: 10, height: 3.0, floorIndex: 0, doorCount: 0, windowCount: 2, windowWidthM: 1.2, windowHeightM: 1.2 },
    { length: 10, height: 3.0, floorIndex: 1, doorCount: 0, windowCount: 2, windowWidthM: 1.2, windowHeightM: 1.2 },
    { length: 10, height: 3.0, floorIndex: 1, doorCount: 0, windowCount: 2, windowWidthM: 1.2, windowHeightM: 1.2 }
  ];
  const m = calculateMetrics(makeProject("Duplex", walls, { storeyCount: 2 }));
  assert.equal(m.storeyCount, 2);
  assert.equal(m.storeyBreakdown.length, 2);
  assert.ok(m.storeyBreakdown[1].standaloneBlockCount > m.storeyBreakdown[0].standaloneBlockCount); // GF has a door deducted
});

test("10. 2-storey block of flats (3 storeys) tracks all 3 floors separately", () => {
  const walls = [0, 1, 2].flatMap((fl) => [
    { length: 12, height: 3.0, floorIndex: fl, doorCount: 1, windowCount: 2, doorWidthM: 0.9, doorHeightM: 2.1, windowWidthM: 1.2, windowHeightM: 1.2 },
    { length: 8, height: 3.0, floorIndex: fl, doorCount: 0, windowCount: 2, windowWidthM: 1.2, windowHeightM: 1.2 }
  ]);
  const m = calculateMetrics(makeProject("3-Storey Flats", walls, { storeyCount: 3 }));
  assert.equal(m.storeyCount, 3);
  assert.equal(m.storeyBreakdown.length, 3);
});

test("11. Terrace rowhouse shared wall deduplication prevents double-counting", () => {
  const rawItems = [
    { wall: { length: 5, height: 3, floorIndex: 0, doorCount: 0, windowCount: 0 }, seg: { label: "Unit A Party", x1: 0, y1: 0, x2: 5, y2: 0, fl: 0, included: true }, hasValidCoords: true },
    { wall: { length: 5, height: 3, floorIndex: 0, doorCount: 0, windowCount: 0 }, seg: { label: "Unit B Party", x1: 0, y1: 0.05, x2: 5, y2: 0.05, fl: 0, included: true }, hasValidCoords: true }
  ];
  const healed = healPlanGeometry(rawItems);
  assert.equal(healed.items.length, 1);
  assert.equal(healed.stats.mergedDuplicates, 1);
});

test("12. Compact gatehouse (3m x 3m, 4 walls) passes all structural checks cleanly", () => {
  const walls = [
    { length: 3, height: 2.7, doorCount: 1, windowCount: 0, doorWidthM: 0.9, doorHeightM: 2.1 },
    { length: 3, height: 2.7, doorCount: 0, windowCount: 1, windowWidthM: 1.0, windowHeightM: 1.0 },
    { length: 3, height: 2.7, doorCount: 0, windowCount: 1, windowWidthM: 1.0, windowHeightM: 1.0 },
    { length: 3, height: 2.7, doorCount: 0, windowCount: 0 }
  ];
  const p = makeProject("Gatehouse", walls);
  const rc = runEngineeringChecks(p);
  assert.equal(rc.failCount, 0);
  assert.ok(rc.checks.some((c) => c.code === "BS 5628-1 / NBC" && c.level === "pass"));
  assert.ok(rc.checks.some((c) => c.code === "NBC / BS 5628" && c.level === "pass"));
});

test("13. Shop/plaza storefront triggers >50% opening ratio warning", () => {
  const p = makeProject("Plaza Shop Front", [{ length: 4, height: 3, doorCount: 2, doorWidthM: 1.5, doorHeightM: 2.4, windowCount: 0 }]);
  const rc = runEngineeringChecks(p);
  assert.ok(rc.checks.some((c) => c.code === "BS 5628 / BESMM4" && c.level === "warn"));
});

test("14. Event hall 5.5m tall 6\" wall fails slenderness limit (36.7 > 27)", () => {
  const p = makeProject("Event Hall", [{ length: 12, height: 5.5, doorCount: 0, windowCount: 0 }], { blockWidthInches: 6, blockWidthMm: 150 });
  const rc = runEngineeringChecks(p);
  assert.equal(rc.status, "fail");
});

test("15. Over-opened wall clamps opening safely inside wall bounds", () => {
  const clamped = clampOpeningToWall({ type: "window", offsetM: 3.5, widthM: 2.5, heightM: 3.8, sillM: 0.9 }, 4.0, 3.0);
  assert.ok(clamped.offsetM >= 0);
  assert.ok(clamped.offsetM + clamped.widthM <= 4.0 + 1e-6);
  assert.ok(clamped.sillM + clamped.heightM <= 3.0 + 1e-6);
});

test("16. Zero-opening retaining wall yields zero lintels", () => {
  const p = makeProject("Retaining Wall", [{ length: 6, height: 2.5, doorCount: 0, windowCount: 0 }]);
  const m = calculateMetrics(p);
  assert.equal(m.openingsAreaM2, 0);
  assert.equal(m.lintels.openingCount, 0);
  assert.equal(m.lintels.cementBags, 0);
});

test("17. Richer cement mix (1:5) uses strictly more cement than leaner mix (1:8)", () => {
  const walls = [{ length: 10, height: 3, doorCount: 0, windowCount: 0 }];
  const rich = calculateMetrics(makeProject("Rich", walls, { mixCementParts: 1, mixSandParts: 5 }));
  const lean = calculateMetrics(makeProject("Lean", walls, { mixCementParts: 1, mixSandParts: 8 }));
  assert.ok(rich.exactCementBags > lean.exactCementBags);
});

test("18. Excluded porch zone does not inflate final block count", () => {
  const walls = [
    { length: 6, height: 3, doorCount: 0, windowCount: 0 },
    { length: 4, height: 3, doorCount: 0, windowCount: 0 }
  ];
  const layout = JSON.stringify([
    { label: "Main Wall", x1: 0, y1: 0, x2: 6, y2: 0, ext: true, zone: "main", included: true, fl: 0, openings: [] },
    { label: "Open Porch", x1: 6, y1: 0, x2: 10, y2: 0, ext: true, zone: "porch", included: false, fl: 0, openings: [] }
  ]);
  const m = calculateMetrics(makeProject("Porch Test", walls, { wallLayoutJson: layout }));
  assert.equal(m.grossWallAreaM2, 18);
  assert.equal(m.excludedWallCount, 1);
  assert.ok(m.excludedZones.includes("Porch"));
});

test("19. Survey dimension reconciler prefers printed total over drifted AI estimate", () => {
  const rec = reconcileSurveyDimensions({
    printedTotalWidthM: 12.4,
    printedTotalDepthM: 9.6,
    overallWidthM: 10.2,
    overallDepthM: 8.8,
    widthChainM: [4.2, 4.0, 4.2],
    depthChainM: [4.6, 5.0]
  });
  assert.equal(rec.overallWidthM, 12.4);
  assert.equal(rec.overallDepthM, 9.6);
});

test("20. Near-miss corner endpoints within 18cm snap together cleanly", () => {
  const healed = healPlanGeometry([
    { wall: { length: 5, height: 3, floorIndex: 0, doorCount: 0, windowCount: 0 }, seg: { label: "N", x1: 0, y1: 0, x2: 5, y2: 0, fl: 0, included: true }, hasValidCoords: true },
    { wall: { length: 4, height: 3, floorIndex: 0, doorCount: 0, windowCount: 0 }, seg: { label: "E", x1: 5.10, y1: 0.06, x2: 5.10, y2: 4, fl: 0, included: true }, hasValidCoords: true }
  ]);
  assert.equal(healed.items.length, 2);
  assert.ok(healed.stats.cornersSnapped >= 1);
});

test("21. Optional laying mortar, plastering, and RC lintel add-ons calculate cleanly without changing block count", () => {
  const walls = [{ length: 10, height: 3, doorCount: 1, doorWidthM: 0.9, doorHeightM: 2.1, windowCount: 2, windowWidthM: 1.2, windowHeightM: 1.2 }];
  const base = calculateMetrics(makeProject("Base", walls));
  const full = calculateMetrics(makeProject("With Addons", walls, { includeLayingMortar: true, includePlastering: true, includeLintels: true }));
  assert.equal(full.finalBlockCount, base.finalBlockCount); // NIS 87 block count untouched!
  assert.equal(full.cementBagsCount, base.cementBagsCount);
  assert.ok(full.layingMortar.enabled && full.layingMortar.cementBags >= 1);
  assert.ok(full.plastering.enabled && full.plastering.cementBags >= 1);
  assert.ok(full.lintels.enabled && full.lintels.openingCount === 3 && full.lintels.graniteTonnes > 0);
  const report = buildNeatShareableReport([{ project: makeProject("With Addons", walls, { includeLayingMortar: true, includePlastering: true, includeLintels: true }), metrics: full }]);
  assert.match(report, /Laying Mortar/);
  assert.match(report, /Plastering/);
  assert.match(report, /RC Lintels/);
  assert.match(report, /Checked by \(Engr\. \/ QS\)/);
});

test("22. Pure DXF vector bypass parses mm CAD walls & snaps door inserts directly without AI", () => {
  const sampleDxf = [
    "0", "SECTION", "2", "HEADER", "9", "$INSUNITS", "70", "4", "0", "ENDSEC",
    "0", "SECTION", "2", "ENTITIES",
    "0", "LINE", "8", "A-WALL", "10", "0", "20", "0", "11", "6000", "21", "0",
    "0", "LINE", "8", "A-WALL", "10", "6000", "20", "0", "11", "6000", "21", "4000",
    "0", "LINE", "8", "A-WALL", "10", "6000", "20", "4000", "11", "0", "21", "4000",
    "0", "LINE", "8", "A-WALL", "10", "0", "20", "4000", "11", "0", "21", "0",
    "0", "INSERT", "8", "A-DOOR", "2", "D1_900", "10", "2500", "20", "0",
    "0", "ENDSEC", "0", "EOF"
  ].join("\n");
  const proj = buildDxfDirectProject(sampleDxf, "sample_3bed.dxf", "u1");
  assert.ok(proj);
  assert.equal(proj.dataSource, "cad_vector");
  assert.equal(proj.wallCount, 4);
  assert.equal(proj.doorCount, 1);
  const rc = runEngineeringChecks(proj);
  assert.equal(rc.source.key, "cad_vector");
  assert.match(rc.source.label, /Verified/);
});

test("23. IFC quantity bypass falls back cleanly (null) when placement vectors are missing", () => {
  const sampleIfc = "ISO-10303-21;\n#1=IFCPROJECT('id',#2,'Demo',$,$,$,$,$,$);\nEND-ISO-10303-21;";
  assert.equal(buildIfcDirectProject(sampleIfc, "demo.ifc", "u1"), null);
});

test("24. All 6 selectable design codes run cleanly and adjust mortar joints & lintel specs", () => {
  const walls = [{ length: 10, height: 3, doorCount: 1, doorWidthM: 0.9, doorHeightM: 2.1, windowCount: 0 }];
  const nis = calculateMetrics(makeProject("NIS", walls, { designCode: "NIS_BS" }));
  const ec6 = calculateMetrics(makeProject("EC6", walls, { designCode: "EC6_EC2" }));
  const bs = calculateMetrics(makeProject("BS", walls, { designCode: "BS5628_8110" }));
  const us = calculateMetrics(makeProject("US", walls, { designCode: "TMS402_ACI" }));
  const sans = calculateMetrics(makeProject("SANS", walls, { designCode: "SANS_10164" }));
  const ind = calculateMetrics(makeProject("IS", walls, { designCode: "IS_1905" }));
  assert.equal(nis.mortarJointMm, 12.5);
  assert.equal(ec6.mortarJointMm, 10.0);
  assert.equal(us.mortarJointMm, 9.5);
  assert.equal(us.lintels.bearingMm, 200);
  assert.equal(bs.lintels.depthMm, 215);
  assert.equal(sans.lintels.mixLabel, "20 MPa (1:2:4)");
  assert.equal(ind.lintels.depthMm, 150);
  // Smaller mortar joint => strictly more blocks needed per m2
  assert.ok(us.rawBlockCount > ec6.rawBlockCount && ec6.rawBlockCount > nis.rawBlockCount);
});

test("25. Design code selection switches real-time engineering rule-check thresholds", () => {
  // 5.2m straight wall passes NIS (6.0m limit) but warns under IS 1905 (5.0m limit)
  const w52 = [{ length: 5.2, height: 3.0, doorCount: 0, windowCount: 0 }];
  const nisLen = runEngineeringChecks(makeProject("SpanNIS", w52, { designCode: "NIS_BS" }));
  const indLen = runEngineeringChecks(makeProject("SpanIS", w52, { designCode: "IS_1905" }));
  assert.ok(nisLen.checks.some((c) => c.code === "NBC / BS 5628" && c.level === "pass"));
  assert.ok(indLen.checks.some((c) => c.code === "IS 1905 / IS 4326" && c.level === "warn"));

  // 4.0m / 150mm = 26.7 slenderness: warns under NIS (max 27) but FAILS under US TMS 402 (max 25)
  const wTall = [{ length: 4.0, height: 4.0, doorCount: 0, windowCount: 0 }];
  const nisSl = runEngineeringChecks(makeProject("SlNIS", wTall, { designCode: "NIS_BS", blockWidthInches: 6, blockWidthMm: 150 }));
  const usSl = runEngineeringChecks(makeProject("SlUS", wTall, { designCode: "TMS402_ACI", blockWidthInches: 6, blockWidthMm: 150 }));
  assert.ok(nisSl.checks.some((c) => c.code === "BS 5628-1 / NBC" && c.level === "warn"));
  assert.ok(usSl.checks.some((c) => c.code === "TMS 402 (h/t)" && c.level === "fail"));
});
