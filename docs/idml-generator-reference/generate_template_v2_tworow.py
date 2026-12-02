#!/usr/bin/env python3
"""
Generator v2 — complete architectural pivot from v1. v1 used a custom XML question/stem/
options tagging scheme (per-question multiple Stories + a BackingStory pointer tree), which
was never how real InDesign documents in this domain are actually authored, and was the root
cause of a long chain of "blank file" bugs (dangling XMLContent references, cross-story
Self-id collisions InDesign silently resolved by discarding content).

Ground truth for v2 is a REAL 27-page bilingual exam paper IDML the user supplied
(Sociology.idml, studied at /private/tmp/sociology_study). It uses:
  - NO custom XML tagging at all (Tags.xml/BackingStory.xml are untouched, essentially empty).
  - Plain paragraph styles to distinguish content: "number" (English stem+number),
    "English" (English options), "Number Hindi" (Hindi stem+number), "Option Hindi Style"
    (Hindi options) — each with real, proven LeftIndent/FirstLineIndent/SpaceBefore/After.
  - Options within one paragraph, separated by <Br/>, each "(A)\\tOption text" (real tab char).
  - One continuously-threaded Story flowing across many linked frames (one frame per page).

Per user's explicit decision (2026-09-14): v2 keeps ONE INDEPENDENT (non-threaded) TextFrame
per question — a deliberate deviation from the real file's single-threaded-story pattern —
so each question's rendered height can be read directly off its own frame geometry later
(needed for the jumbling/height-tracking workflow). Everything else matches the real file
exactly: page geometry, Page/Spread ItemTransform conventions, the Descriptor list fix, the
Spread pasteboard-stacking fix, real paragraph style names/attributes, and no XML tagging.

Images are deliberately NOT implemented yet — out of scope until this plain-text architecture
is confirmed working via a real round-trip.
"""
import os
import re
import shutil
import tempfile
import zipfile
import xml.etree.ElementTree as ET

BASE = "/private/tmp/sociology_study"
OUT_ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "DesignAssets", "IdmlTemplates")
WORK = os.path.join(tempfile.gettempdir(), "gen_work_v2")

# Real, proven values read directly from Sociology.idml — not guessed.
PAGE_WIDTH = 576
PAGE_HEIGHT = 720
MARGIN = 36
FRAME_WIDTH = PAGE_WIDTH - 2 * MARGIN
PAGE_TX = -PAGE_WIDTH / 2     # matches Sociology's Page ItemTransform tx, constant every page
PAGE_TY = -PAGE_HEIGHT / 2    # matches Sociology's Page ItemTransform ty, constant every page
LAYER = "uba"                 # real Layer Self id declared on <Document> in Sociology
MASTER = "ubb"                # real AppliedMaster id used by every real page
SPREAD_Y_GAP = 180            # real pasteboard gap between spreads (939.685-759.685 AND 900-720 both confirm this is a fixed constant)

SLOT_HEIGHT_SINGLE = 110
# Side-by-side columns means each language's column is only as tall as ONE stem+4-options block
# (same as SINGLE mode), not both stacked — so bilingual no longer needs double the slot height.
SLOT_HEIGHT_BILINGUAL = 110
QUESTIONS_PER_PAGE_SINGLE = int((PAGE_HEIGHT - 2 * MARGIN) // SLOT_HEIGHT_SINGLE)
QUESTIONS_PER_PAGE_BILINGUAL = int((PAGE_HEIGHT - 2 * MARGIN) // SLOT_HEIGHT_BILINGUAL)
COLUMN_GUTTER = 18  # matches real Sociology file's ColumnGutter between English/Hindi columns
FONT_SIZE = 12  # real donor's paragraph styles default to 11pt; +1 per user request re: excess gap

_id_counter = [0]
def next_id(prefix):
    _id_counter[0] += 1
    return f"{prefix}{_id_counter[0]:05x}"


def _options_paragraph(style, options):
    # Trailing <Br/> after the LAST option too (not just between options) — real-round-trip
    # evidence (screenshot from the user) showed that without it, this paragraph runs straight
    # into the next ParagraphStyleRange on the same visual line instead of breaking to a new
    # paragraph. The real Sociology donor's own options paragraph had no trailing Br, but we never
    # independently confirmed how THAT specific transition renders — this is a directly-tested fix.
    runs = []
    for i, opt in enumerate(options):
        label = chr(ord('A') + i)
        runs.append(f"<Content>({label})\t{opt}</Content>")
        if i < len(options) - 1:
            runs.append("<Br />")
    body = "\n\t\t\t\t\t\t\t\t".join(runs)
    # The trailing Br (needed to properly terminate the paragraph — without it, the next
    # paragraph runs onto the same line, per earlier real-round-trip evidence) is split into its
    # own small-PointSize CharacterStyleRange, so it contributes a minimal sliver of blank line
    # height instead of a full extra line at FONT_SIZE — real, rendered height savings, unlike a
    # MinimumHeight floor that does nothing once real content already exceeds it.
    return f"""			<ParagraphStyleRange AppliedParagraphStyle="ParagraphStyle/{style}" LeftIndent="20" FirstLineIndent="-20" SpaceBefore="0" SpaceAfter="0">
				<CharacterStyleRange AppliedCharacterStyle="CharacterStyle/$ID/[No character style]" PointSize="{FONT_SIZE}">
					{body}
				</CharacterStyleRange>
				<CharacterStyleRange AppliedCharacterStyle="CharacterStyle/$ID/[No character style]" PointSize="3">
					<Br />
				</CharacterStyleRange>
			</ParagraphStyleRange>
"""


IMAGE_BOX_HEIGHT = 40  # 70 -> 55 -> 40 per user feedback (2026-09-14): building in buffer margin


def _image_placeholder_xml():
    # Empty graphic frame — no Image/Link child, just a reserved anchored box the human places a
    # real image into via InDesign (File > Place) during the correction pass. Rectangle +
    # AnchoredObjectSetting pattern is the exact one validated via real InDesign round-trip
    # earlier this session; the custom XMLElement/diagram tag wrapper from v1 is deliberately
    # dropped, matching v2's no-custom-XML-tagging architecture (and MCQ-Merged's own real,
    # tag-free inline image pattern).
    #
    # This no longer sits inline within the stem paragraph — it's the sole content of its own
    # dedicated table row (see bilingual_table_story_xml), so no manual Br-based spacing is
    # needed here at all. The earlier inline+Br approach was the actual root cause of the
    # English/Hindi placeholders landing at different heights: a FIXED number of Brs added on
    # top of a VARIABLE number of wrapped stem lines put the two boxes at different absolute
    # positions whenever the two languages' stems wrapped to different line counts. A dedicated
    # row shares its own top edge across both columns regardless of stem length — same fix
    # already used for options alignment.
    rect_id = next_id("rct")
    return f"""			<ParagraphStyleRange AppliedParagraphStyle="ParagraphStyle/$ID/NormalParagraphStyle">
				<CharacterStyleRange AppliedCharacterStyle="CharacterStyle/$ID/[No character style]">
					<Rectangle Self="{rect_id}" ContentType="GraphicType" StoryTitle="$ID/" GradientFillStart="0 0" GradientFillLength="0" GradientFillAngle="0" GradientStrokeStart="0 0" GradientStrokeLength="0" GradientStrokeAngle="0" Locked="false" LocalDisplaySetting="Default" GradientFillHiliteLength="0" GradientFillHiliteAngle="0" GradientStrokeHiliteLength="0" GradientStrokeHiliteAngle="0" AppliedObjectStyle="ObjectStyle/$ID/[None]" Visible="true" Name="$ID/" ItemTransform="1 0 0 1 60 0">
						<Properties>
							<PathGeometry>
								<GeometryPathType PathOpen="false">
									<PathPointArray>
										<PathPointType Anchor="-60 0" LeftDirection="-60 0" RightDirection="-60 0" />
										<PathPointType Anchor="-60 {IMAGE_BOX_HEIGHT}" LeftDirection="-60 {IMAGE_BOX_HEIGHT}" RightDirection="-60 {IMAGE_BOX_HEIGHT}" />
										<PathPointType Anchor="60 {IMAGE_BOX_HEIGHT}" LeftDirection="60 {IMAGE_BOX_HEIGHT}" RightDirection="60 {IMAGE_BOX_HEIGHT}" />
										<PathPointType Anchor="60 0" LeftDirection="60 0" RightDirection="60 0" />
									</PathPointArray>
								</GeometryPathType>
							</PathGeometry>
						</Properties>
						<AnchoredObjectSetting AnchoredPosition="Inline" AnchorYoffset="0" />
						<TextWrapPreference Inverse="false" ApplyToMasterPageOnly="false" TextWrapSide="BothSides" TextWrapMode="None">
							<Properties>
								<TextWrapOffset Top="0" Left="0" Bottom="0" Right="0" />
							</Properties>
						</TextWrapPreference>
					</Rectangle>
				</CharacterStyleRange>
				<CharacterStyleRange AppliedCharacterStyle="CharacterStyle/$ID/[No character style]" PointSize="3">
					<Br />
				</CharacterStyleRange>
			</ParagraphStyleRange>
"""


def _stem_paragraph(style, qnum, text):
    return f"""			<ParagraphStyleRange AppliedParagraphStyle="ParagraphStyle/{style}" LeftIndent="24" FirstLineIndent="-24" SpaceAfter="1" BulletsAndNumberingListType="NoList">
				<CharacterStyleRange AppliedCharacterStyle="CharacterStyle/$ID/[No character style]" PointSize="{FONT_SIZE}">
					<Content>{qnum:02d}.\t{text}</Content>
				</CharacterStyleRange>
				<CharacterStyleRange AppliedCharacterStyle="CharacterStyle/$ID/[No character style]" PointSize="3">
					<Br />
				</CharacterStyleRange>
			</ParagraphStyleRange>
"""


def stem_options_story_xml(story_id, qnum, stem_style, options_style, stem_text, options, has_image=False):
    # ONE language's content only — the real manuscript places English and
    # Hindi SIDE BY SIDE (two columns) for the same question, not stacked. Side-by-side means two
    # independent frames, so each language gets its own Story (reused for SINGLE-language mode
    # too, just with one frame instead of two).
    image_block = _image_placeholder_xml() if has_image else ""
    body = _stem_paragraph(stem_style, qnum, stem_text) + image_block + _options_paragraph(options_style, options)
    return f"""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<idPkg:Story xmlns:idPkg="http://ns.adobe.com/AdobeInDesign/idml/1.0/packaging" DOMVersion="21.4">
	<Story Self="{story_id}" AppliedTOCStyle="n" UserText="true" IsEndnoteStory="false" TrackChanges="false" StoryTitle="$ID/" AppliedNamedGrid="n">
		<StoryPreference OpticalMarginAlignment="false" OpticalMarginSize="12" FrameType="TextFrameType" StoryOrientation="Horizontal" StoryDirection="LeftToRightDirection" />
		<InCopyExportOption IncludeGraphicProxies="true" IncludeAllResources="false" />
{body}	</Story>
</idPkg:Story>
"""


def _table_cell_xml(cell_id, name, body, top_inset=6, bottom_inset=6):
    return f"""					<Cell Self="{cell_id}" Name="{name}" RowSpan="1" ColumnSpan="1" CellType="TextTypeCell" TextTopInset="{top_inset}" TextLeftInset="6" TextBottomInset="{bottom_inset}" TextRightInset="6" ClipContentToTextCell="false" AppliedCellStyle="CellStyle/$ID/[None]" AppliedCellStylePriority="0" LeftInset="6" TopInset="{top_inset}" RightInset="6" BottomInset="{bottom_inset}" ClipContentToCell="false">
{body}					</Cell>
"""


STEM_ROW_HEIGHT = 12     # 20 -> 16 -> 12 per user feedback (2026-09-14): freeing space so Q4's options don't get cut on a page with multiple image questions
IMAGE_ROW_HEIGHT = IMAGE_BOX_HEIGHT
OPTIONS_ROW_HEIGHT = 20


def bilingual_table_story_xml(story_id, table_id, col_width, questions):
    # A real IDML Table, structure copied directly from the Sociology donor's own bilingual
    # question tables (25 tables found there, one per page, ColumnCount=2 — the same "2-column
    # table" pattern this generates). Two or three rows per question — stem row, an OPTIONAL
    # dedicated image row (only for questions with has_image), then options row — never image
    # content inline within the stem paragraph. A dedicated row shares its own top edge across
    # both columns regardless of how many lines either language's content wrapped to, which is
    # what keeps stem/image/options all aligned between English and Hindi (same fix already
    # proven for options alignment; the earlier inline-image-with-Brs approach broke this exact
    # guarantee since Br count doesn't adapt to variable stem line-wrap length).
    row_types = []  # parallel list: "stem" | "image" | "options", one entry per row index
    cells = []
    row_idx = 0
    for qnum, stem_en, options_en, stem_hi, options_hi, has_image in questions:
        stem_row = row_idx
        row_idx += 1
        row_types.append("stem")
        # Slightly reduced bottom inset when an image follows directly below (per user feedback:
        # "reduce the distance between Text and Image by 1 Unit") — normal spacing otherwise.
        stem_bottom_inset = 2 if has_image else 6
        en_stem = _stem_paragraph("number", qnum, stem_en)
        hi_stem = _stem_paragraph("Number Hindi", qnum, stem_hi)
        cells.append(_table_cell_xml(next_id("tci"), f"0:{stem_row}", en_stem, top_inset=6, bottom_inset=stem_bottom_inset))
        cells.append(_table_cell_xml(next_id("tci"), f"1:{stem_row}", hi_stem, top_inset=6, bottom_inset=stem_bottom_inset))

        if has_image:
            image_row = row_idx
            row_idx += 1
            row_types.append("image")
            # Reduced insets on both sides — tighter gap to the stem above and to the options
            # row below ("reduce 1 Unit from Image to the next question").
            cells.append(_table_cell_xml(next_id("tci"), f"0:{image_row}", _image_placeholder_xml(), top_inset=2, bottom_inset=2))
            cells.append(_table_cell_xml(next_id("tci"), f"1:{image_row}", _image_placeholder_xml(), top_inset=2, bottom_inset=2))

        options_row = row_idx
        row_idx += 1
        row_types.append("options")
        en_opts = _options_paragraph("English", options_en)
        hi_opts = _options_paragraph("Option Hindi Style", options_hi)
        cells.append(_table_cell_xml(next_id("tci"), f"0:{options_row}", en_opts))
        cells.append(_table_cell_xml(next_id("tci"), f"1:{options_row}", hi_opts))

    total_rows = row_idx
    row_heights = {"stem": STEM_ROW_HEIGHT, "image": IMAGE_ROW_HEIGHT, "options": OPTIONS_ROW_HEIGHT}
    rows_xml = "\n".join(
        f'\t\t\t\t\t<Row Self="{next_id("trw")}" Name="{i}" TextTopInset="6" TextLeftInset="6" TextBottomInset="6" TextRightInset="6" ClipContentToTextCell="false" MinimumHeight="{row_heights[row_types[i]]}" />'
        for i in range(total_rows)
    )
    columns_xml = (
        f'\t\t\t\t\t<Column Self="{table_id}Column0" Name="0" TextTopInset="6" TextLeftInset="6" TextBottomInset="6" TextRightInset="6" ClipContentToTextCell="false" SingleColumnWidth="{col_width}" />\n'
        f'\t\t\t\t\t<Column Self="{table_id}Column1" Name="1" TextTopInset="6" TextLeftInset="6" TextBottomInset="6" TextRightInset="6" ClipContentToTextCell="false" SingleColumnWidth="{col_width}" />'
    )
    cells_xml = "".join(cells)
    return f"""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<idPkg:Story xmlns:idPkg="http://ns.adobe.com/AdobeInDesign/idml/1.0/packaging" DOMVersion="21.4">
	<Story Self="{story_id}" AppliedTOCStyle="n" UserText="true" IsEndnoteStory="false" TrackChanges="false" StoryTitle="$ID/" AppliedNamedGrid="n">
		<StoryPreference OpticalMarginAlignment="false" OpticalMarginSize="12" FrameType="TextFrameType" StoryOrientation="Horizontal" StoryDirection="LeftToRightDirection" />
		<InCopyExportOption IncludeGraphicProxies="true" IncludeAllResources="false" />
		<ParagraphStyleRange AppliedParagraphStyle="ParagraphStyle/$ID/NormalParagraphStyle">
			<CharacterStyleRange AppliedCharacterStyle="CharacterStyle/$ID/[No character style]">
				<Table Self="{table_id}" HeaderRowCount="0" FooterRowCount="0" TextTopInset="6" TextLeftInset="6" TextBottomInset="6" TextRightInset="6" ClipContentToTextCell="false" BodyRowCount="{total_rows}" ColumnCount="2" AppliedTableStyle="TableStyle/$ID/[Basic Table]" TableDirection="LeftToRightDirection" LeftInset="6" TopInset="6" RightInset="6" BottomInset="6">
{rows_xml}
{columns_xml}
{cells_xml}				</Table>
			</CharacterStyleRange>
		</ParagraphStyleRange>
	</Story>
</idPkg:Story>
"""


def text_frame_xml(frame_id, parent_story, x, y, width, height):
    return f"""		<TextFrame Self="{frame_id}" ParentStory="{parent_story}" PreviousTextFrame="n" NextTextFrame="n" ContentType="TextType" ParentInterfaceChangeCount="" TargetInterfaceChangeCount="" LastUpdatedInterfaceChangeCount="" OverriddenPageItemProps="" BeforeGroupingLayerPosition="-1" HorizontalLayoutConstraints="FlexibleDimension FixedDimension FlexibleDimension" VerticalLayoutConstraints="FlexibleDimension FixedDimension FlexibleDimension" FlexItemWidthMode="FlexFixed" FlexItemHeightMode="FlexFixed" GradientFillStart="0 0" GradientFillLength="0" GradientFillAngle="0" GradientStrokeStart="0 0" GradientStrokeLength="0" GradientStrokeAngle="0" ItemLayer="{LAYER}" Locked="false" LocalDisplaySetting="Default" GradientFillHiliteLength="0" GradientFillHiliteAngle="0" GradientStrokeHiliteLength="0" GradientStrokeHiliteAngle="0" AppliedObjectStyle="ObjectStyle/$ID/[Normal Text Frame]" Visible="true" Name="$ID/" ItemTransform="1 0 0 1 {x} {y}">
			<Properties>
				<PathGeometry>
					<GeometryPathType PathOpen="false">
						<PathPointArray>
							<PathPointType Anchor="0 0" LeftDirection="0 0" RightDirection="0 0" />
							<PathPointType Anchor="0 {height}" LeftDirection="0 {height}" RightDirection="0 {height}" />
							<PathPointType Anchor="{width} {height}" LeftDirection="{width} {height}" RightDirection="{width} {height}" />
							<PathPointType Anchor="{width} 0" LeftDirection="{width} 0" RightDirection="{width} 0" />
						</PathPointArray>
					</GeometryPathType>
				</PathGeometry>
			</Properties>
			<TextFramePreference TextColumnCount="1" TextColumnFixedWidth="{width}" TextColumnMaxWidth="0" AutoSizingType="HeightOnly" AutoSizingReferencePoint="CenterPoint" UseMinimumHeightForAutoSizing="false" MinimumHeightForAutoSizing="0" UseMinimumWidthForAutoSizing="false" MinimumWidthForAutoSizing="0" UseNoLineBreaksForAutoSizing="false">
				<Properties>
					<InsetSpacing type="list">
						<ListItem type="unit">0</ListItem>
						<ListItem type="unit">0</ListItem>
						<ListItem type="unit">0</ListItem>
						<ListItem type="unit">0</ListItem>
					</InsetSpacing>
				</Properties>
			</TextFramePreference>
			<TextWrapPreference Inverse="false" ApplyToMasterPageOnly="false" TextWrapSide="BothSides" TextWrapMode="None">
				<Properties>
					<TextWrapOffset Top="0" Left="0" Bottom="0" Right="0" />
				</Properties>
			</TextWrapPreference>
			<ObjectExportOption EpubType="$ID/" SizeType="DefaultSize" CustomSize="$ID/" PreserveAppearanceFromLayout="PreserveAppearanceDefault" EpubAriaRole="$ID/" EpubAriaLabel="$ID/" EpubAriaLabelSourceType="AutomaticARIALabel" AltTextGenerationError="false" AltTextCropSyncRect="" AIGeneratedAltText="false" AltTextSourceType="SourceXMLStructure" ActualTextSourceType="SourceXMLStructure" CustomAltText="$ID/" CustomActualText="$ID/" ApplyTagType="TagFromStructure" ImageConversionType="JPEG" ImageExportResolution="Ppi300" GIFOptionsPalette="AdaptivePalette" GIFOptionsInterlaced="true" JPEGOptionsQuality="High" JPEGOptionsFormat="BaselineEncoding" ImageAlignment="AlignLeft" ImageSpaceBefore="0" ImageSpaceAfter="0" UseImagePageBreak="false" ImagePageBreak="PageBreakBefore" CustomImageAlignment="false" SpaceUnit="CssPixel" CustomLayout="false" CustomLayoutType="AlignmentAndSpacing">
				<Properties>
					<AltMetadataProperty NamespacePrefix="$ID/" PropertyPath="$ID/" />
					<ActualMetadataProperty NamespacePrefix="$ID/" PropertyPath="$ID/" />
				</Properties>
			</ObjectExportOption>
		</TextFrame>
"""


def spread_xml(spread_id, page_id, page_name, frames_xml, spread_ty, page_number, multi_page):
    if multi_page:
        long_items = (f'<ListItem type="long">{page_number}</ListItem>\n'
                      f'\t\t\t\t\t<ListItem type="long">{page_number}</ListItem>')
    else:
        long_items = f'<ListItem type="long">{page_number}</ListItem>'
    return f"""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<idPkg:Spread xmlns:idPkg="http://ns.adobe.com/AdobeInDesign/idml/1.0/packaging" DOMVersion="21.4">
	<Spread Self="{spread_id}" FlattenerOverride="Default" SpreadHidden="false" AllowPageShuffle="true" ItemTransform="1 0 0 1 0 {spread_ty}" ShowMasterItems="true" PageCount="1" BindingLocation="0" PageTransitionType="None" PageTransitionDirection="NotApplicable" PageTransitionDuration="Medium">
		<FlattenerPreference LineArtAndTextResolution="300" GradientAndMeshResolution="150" ClipComplexRegions="false" ConvertAllStrokesToOutlines="false" ConvertAllTextToOutlines="false">
			<Properties>
				<RasterVectorBalance type="double">50</RasterVectorBalance>
			</Properties>
		</FlattenerPreference>
		<Page Self="{page_id}" AppliedAlternateLayout="ub5" LayoutRule="UseMaster" SnapshotBlendingMode="IgnoreLayoutSnapshots" OptionalPage="false" GeometricBounds="0 0 {PAGE_HEIGHT} {PAGE_WIDTH}" ItemTransform="1 0 0 1 {PAGE_TX} {PAGE_TY}" Name="{page_name}" AppliedTrapPreset="TrapPreset/$ID/kDefaultTrapStyleName" OverrideList="" AppliedMaster="{MASTER}" MasterPageTransform="1 0 0 1 0 0" TabOrder="" GridStartingPoint="TopOutside" UseMasterGrid="true">
			<Properties>
				<Descriptor type="list">
					<ListItem type="string"></ListItem>
					<ListItem type="enumeration">Arabic</ListItem>
					<ListItem type="boolean">true</ListItem>
					<ListItem type="boolean">false</ListItem>
					{long_items}
					<ListItem type="string"></ListItem>
				</Descriptor>
				<PageColor type="enumeration">UseMasterColor</PageColor>
			</Properties>
			<MarginPreference ColumnCount="1" ColumnGutter="12" Top="{MARGIN}" Bottom="{MARGIN}" Left="{MARGIN}" Right="{MARGIN}" ColumnDirection="Horizontal" ColumnsPositions="0 {PAGE_WIDTH - 2*MARGIN}" />
			<GridDataInformation FontStyle="Regular" PointSize="12" CharacterAki="0" LineAki="9" HorizontalScale="100" VerticalScale="100" LineAlignment="LeftOrTopLineJustify" GridAlignment="AlignEmCenter" CharacterAlignment="AlignEmCenter">
				<Properties>
					<AppliedFont type="string">Minion Pro</AppliedFont>
				</Properties>
			</GridDataInformation>
		</Page>
{frames_xml}	</Spread>
</idPkg:Spread>
"""


def rough_work_story_xml(story_id):
    return f"""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<idPkg:Story xmlns:idPkg="http://ns.adobe.com/AdobeInDesign/idml/1.0/packaging" DOMVersion="21.4">
	<Story Self="{story_id}" AppliedTOCStyle="n" UserText="true" IsEndnoteStory="false" TrackChanges="false" StoryTitle="$ID/" AppliedNamedGrid="n">
		<StoryPreference OpticalMarginAlignment="false" OpticalMarginSize="12" FrameType="TextFrameType" StoryOrientation="Horizontal" StoryDirection="LeftToRightDirection" />
		<InCopyExportOption IncludeGraphicProxies="true" IncludeAllResources="false" />
		<ParagraphStyleRange AppliedParagraphStyle="ParagraphStyle/$ID/NormalParagraphStyle" Justification="CenterAlign">
			<CharacterStyleRange AppliedCharacterStyle="CharacterStyle/$ID/[No character style]" FontStyle="Bold" PointSize="14">
				<Content>FOR ROUGH WORK ONLY</Content>
				<Br />
			</CharacterStyleRange>
		</ParagraphStyleRange>
	</Story>
</idPkg:Story>
"""


def build_template(num_questions, language, out_name, questions_per_page=None, rough_work_pages=0,
                    has_image_fn=lambda qnum: False):
    """language: 'SINGLE' or 'BILINGUAL'. No per-language question-count doubling here (unlike
    v1) — each question is ONE frame containing both languages when BILINGUAL, matching the
    real file's interleaved-per-question convention, not a two-section assumption.

    questions_per_page: overrides the default slot sizing — driven by the real print-page
    budget (Page Count Master target), not a structural guess. slot_height is derived FROM this,
    not the other way around, so the layout always lands on exactly the requested count per page.
    rough_work_pages: appends this many blank "FOR ROUGH WORK ONLY" pages after the question
    content, to pad the content page count up to a fixed print-budget target."""
    if os.path.exists(WORK):
        shutil.rmtree(WORK)
    shutil.copytree(BASE, WORK)

    # Remove the original 27 real Spreads and the one big threaded Story — keep uf9/u10f
    # (referenced by the MasterSpread for header/footer) and the master/resources untouched.
    for fn in os.listdir(f"{WORK}/Spreads"):
        os.remove(f"{WORK}/Spreads/{fn}")
    os.remove(f"{WORK}/Stories/Story_u12c.xml")

    # World-Ready Paragraph Composer on the Hindi text only, per user request. The real donor's
    # "Number Hindi"/"Option Hindi Style" ParagraphStyles (and everything else) default to plain
    # "HL Composer" (standard Adobe Paragraph Composer) — the actual IDML value for World-Ready is
    # "HL Composer Optyca" (confirmed via Adobe community references, not guessed). Scoped to just
    # these two style blocks so English styles are untouched.
    styles_path = f"{WORK}/Resources/Styles.xml"
    styles_xml = open(styles_path, encoding="utf-8").read()
    for hindi_style in ("Number Hindi", "Option Hindi Style"):
        pattern = re.compile(
            r'(<ParagraphStyle Self="ParagraphStyle/' + re.escape(hindi_style) + r'"[^>]*Composer=")HL Composer(")'
        )
        styles_xml, n = pattern.subn(r'\1HL Composer Optyca\2', styles_xml)
        assert n == 1, f"expected exactly one Composer attribute on '{hindi_style}', found {n}"
    open(styles_path, "w", encoding="utf-8").write(styles_xml)

    if questions_per_page is not None:
        per_page = questions_per_page
        slot_height = (PAGE_HEIGHT - 2 * MARGIN) / per_page
    else:
        slot_height = SLOT_HEIGHT_BILINGUAL if language == "BILINGUAL" else SLOT_HEIGHT_SINGLE
        per_page = QUESTIONS_PER_PAGE_BILINGUAL if language == "BILINGUAL" else QUESTIONS_PER_PAGE_SINGLE

    all_stories_ids = []
    all_spread_ids = []
    frames_by_page = []

    if language == "BILINGUAL":
        # One Table per page (2 columns: English/Hindi, one row per question) instead of
        # independent per-language frames — real-round-trip feedback showed independent frames
        # go out of sync when one language's text for a question is longer than the other's,
        # since each frame's position is computed from a fixed slot index, not from actual
        # accumulated content height. A real IDML Table (see bilingual_table_story_xml) has
        # InDesign natively grow each Row to fit its tallest cell and push subsequent rows down —
        # exactly the real Sociology donor's own pattern for this same layout.
        col_width = (FRAME_WIDTH - COLUMN_GUTTER) / 2
        questions = []
        for qnum in range(1, num_questions + 1):
            stem_en = f"Sample question text placeholder for question {qnum} ?"
            options_en = [f"Option {qnum}-A", f"Option {qnum}-B", f"Option {qnum}-C", f"Option {qnum}-D"]
            stem_hi = f"प्रश्न क्रमांक {qnum} के लिए नमूना पाठ ?"
            options_hi = [f"विकल्प {qnum}-अ", f"विकल्प {qnum}-ब", f"विकल्प {qnum}-स", f"विकल्प {qnum}-द"]
            questions.append((qnum, stem_en, options_en, stem_hi, options_hi, has_image_fn(qnum)))

        for page_start in range(0, len(questions), per_page):
            page_questions = questions[page_start:page_start + per_page]
            story_id = next_id("qst")
            table_id = next_id("tbl")
            with open(f"{WORK}/Stories/Story_{story_id}.xml", "w", encoding="utf-8") as f:
                f.write(bilingual_table_story_xml(story_id, table_id, col_width, page_questions))
            all_stories_ids.append(story_id)
            frame_id = next_id("qfr")
            x = PAGE_TX + MARGIN
            y = PAGE_TY + MARGIN
            frame = text_frame_xml(frame_id, story_id, x, y, FRAME_WIDTH, PAGE_HEIGHT - 2 * MARGIN)
            frames_by_page.append([frame])
    else:
        current_page_frames = []
        slot_in_page = 0
        for qnum in range(1, num_questions + 1):
            stem_en = f"Sample question text placeholder for question {qnum} ?"
            options_en = [f"Option {qnum}-A", f"Option {qnum}-B", f"Option {qnum}-C", f"Option {qnum}-D"]

            if slot_in_page >= per_page:
                frames_by_page.append(current_page_frames)
                current_page_frames = []
                slot_in_page = 0

            y = PAGE_TY + MARGIN + slot_in_page * slot_height
            story_id = next_id("qst")
            with open(f"{WORK}/Stories/Story_{story_id}.xml", "w", encoding="utf-8") as f:
                f.write(stem_options_story_xml(story_id, qnum, "number", "English", stem_en, options_en,
                                                has_image_fn(qnum)))
            all_stories_ids.append(story_id)
            x = PAGE_TX + MARGIN
            frame_id = next_id("qfr")
            current_page_frames.append(text_frame_xml(frame_id, story_id, x, y, FRAME_WIDTH, slot_height - 10))

            slot_in_page += 1

        if current_page_frames:
            frames_by_page.append(current_page_frames)

    for _ in range(rough_work_pages):
        rw_story_id = next_id("rws")
        with open(f"{WORK}/Stories/Story_{rw_story_id}.xml", "w", encoding="utf-8") as f:
            f.write(rough_work_story_xml(rw_story_id))
        all_stories_ids.append(rw_story_id)
        rw_frame_id = next_id("rwf")
        rw_y = PAGE_TY + MARGIN + (PAGE_HEIGHT - 2 * MARGIN) / 2 - 10
        rw_frame = text_frame_xml(rw_frame_id, rw_story_id, PAGE_TX + MARGIN, rw_y, FRAME_WIDTH, 20)
        frames_by_page.append([rw_frame])

    total_pages = len(frames_by_page)
    spread_files = []
    first_page_id = None
    for i, frames in enumerate(frames_by_page):
        spread_id = next_id("spd")
        page_id = next_id("pg")
        if first_page_id is None:
            first_page_id = page_id
        all_spread_ids.append(spread_id)
        spread_ty = i * (PAGE_HEIGHT + SPREAD_Y_GAP)
        with open(f"{WORK}/Spreads/Spread_{spread_id}.xml", "w", encoding="utf-8") as f:
            f.write(spread_xml(spread_id, page_id, str(i + 1), "".join(frames), spread_ty, i + 1, total_pages > 1))
        spread_files.append(spread_id)

    # --- designmap.xml: drop the 27 real Spread + Story_u12c registrations, add ours. ---
    designmap_path = f"{WORK}/designmap.xml"
    dm = open(designmap_path, encoding="utf-8").read()
    dm = re.sub(r'\t?<idPkg:Spread src="Spreads/Spread_[^"]*" />\n?', "", dm)
    dm = dm.replace('\t<idPkg:Story src="Stories/Story_u12c.xml" />\n', "")
    story_registrations = "\n".join(f'\t<idPkg:Story src="Stories/Story_{sid}.xml" />' for sid in all_stories_ids)
    spread_registrations = "\n".join(f'\t<idPkg:Spread src="Spreads/Spread_{sid}.xml" />' for sid in all_spread_ids)
    # Insert new registrations right after the MasterSpread registration line, Spreads before
    # Stories — matching the real file's own registration order exactly (MasterSpread, all
    # Spreads, then all Stories at the end).
    dm = dm.replace('<idPkg:MasterSpread src="MasterSpreads/MasterSpread_ubb.xml" />',
                     f'<idPkg:MasterSpread src="MasterSpreads/MasterSpread_ubb.xml" />\n{spread_registrations}\n{story_registrations}')
    new_story_list = "uf9 u10f u99 " + " ".join(all_stories_ids)
    dm = re.sub(r'StoryList="[^"]*"', f'StoryList="{new_story_list}"', dm)

    # <Section Self="ub5" Length="27" AlternateLayoutLength="27" ... PageStart="u129" ...>
    # governs page numbering for the WHOLE document. I deleted all 27 original pages (including
    # u129) but never touched this element — leaving a Section claiming 27 pages exist and
    # pointing PageStart at a Page Self id that no longer exists in the document. Same class of
    # dangling-reference bug found (and fixed) in v1's designmap.xml — dropped by accident in the
    # v2 rewrite. Repoint it at the real page count and the real first generated page.
    old_section_match = re.search(r'<Section Self="ub5"[^>]*/?>', dm)
    assert old_section_match, "Section ub5 not found — donor structure may have changed"
    old_section = old_section_match.group(0)
    new_section = re.sub(r'Length="\d+"', f'Length="{total_pages}"', old_section)
    new_section = re.sub(r'AlternateLayoutLength="\d+"', f'AlternateLayoutLength="{total_pages}"', new_section)
    new_section = re.sub(r'PageStart="[^"]*"', f'PageStart="{first_page_id}"', new_section)
    dm = dm.replace(old_section, new_section)

    open(designmap_path, "w", encoding="utf-8").write(dm)

    # --- Validate. ---
    ok = True
    for root, _, files in os.walk(WORK):
        for fn in files:
            if fn.endswith(".xml"):
                fp = os.path.join(root, fn)
                try:
                    ET.parse(fp)
                except ET.ParseError as e:
                    print("XML INVALID:", fp, e)
                    ok = False
    if not ok:
        raise SystemExit("Validation failed — not packaging.")

    per_file_selfs = {}
    for root, _, files in os.walk(WORK):
        for fn in files:
            if fn.endswith(".xml"):
                fp = os.path.join(root, fn)
                per_file_selfs[fp] = re.findall(r'Self="([a-zA-Z0-9]+)"', open(fp, encoding="utf-8").read())
    for fp, selfs in per_file_selfs.items():
        internal_dupes = {s for s in selfs if selfs.count(s) > 1}
        if internal_dupes:
            raise SystemExit(f"Duplicate Self ids within {fp}: {internal_dupes}")
    all_cross_file = [s for selfs in per_file_selfs.values() for s in selfs]
    cross_dupes = {s for s in all_cross_file if all_cross_file.count(s) > 1}
    if cross_dupes:
        raise SystemExit(f"Duplicate Self ids across files: {cross_dupes}")

    print(f"{out_name}: {num_questions} question(s), {len(frames_by_page)} page(s), "
          f"{per_page}/page — all validation checks passed")

    # --- Package. ---
    os.makedirs(OUT_ROOT, exist_ok=True)
    out_path = f"{OUT_ROOT}/{out_name}.idml"
    files_to_zip = []
    for root, _, files in os.walk(WORK):
        for fn in files:
            full = os.path.join(root, fn)
            rel = os.path.relpath(full, WORK)
            files_to_zip.append(rel)
    files_to_zip.remove("mimetype")
    files_to_zip.sort()
    with zipfile.ZipFile(out_path, "w") as zf:
        zf.write(f"{WORK}/mimetype", "mimetype", compress_type=zipfile.ZIP_STORED)
        for rel in files_to_zip:
            zf.write(os.path.join(WORK, rel), rel, compress_type=zipfile.ZIP_DEFLATED)
    print("wrote", out_path)
    return out_path
