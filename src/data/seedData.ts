import JSZip from 'jszip';
import {
  DEFAULT_PARAMETER_SET_ID,
  DEFAULT_SCHEDULER_VERSION,
  createDefaultFsrsParameterSet,
  type RushCollection,
} from '../types/rush';
import {
  buildPlainTextPreview,
  computeNoteContentHash,
  createNoteBlock,
  encodeNoteDocument,
} from '../utils/noteCodec';
import type { BinaryAttachmentRecord } from '../utils/rushfileEngine';
import { sha256Hex } from '../utils/sha256';

/**
 * Generates a real, minimal multi-page PDF binary document so single-tap PDF opening
 * works immediately in the browser on first load without external downloads.
 */
function buildMinimalPdfBytes(title: string, lines: string[]): Uint8Array {
  const esc = (s: string) => s.replace(/\\/g, '\\\\').replace(/\(/g, '\\(').replace(/\)/g, '\\)');
  const textOps = [
    'BT',
    '/F1 18 Tf',
    '54 730 Td',
    `(${esc(title)}) Tj`,
    '/F1 11 Tf',
    '0 -28 Td',
    ...lines.flatMap((line) => [`(${esc(line)}) Tj`, '0 -18 Td']),
    'ET',
  ].join('\n');

  const objects: string[] = [
    '1 0 obj << /Type /Catalog /Pages 2 0 R >> endobj',
    '2 0 obj << /Type /Pages /Kids [3 0 R] /Count 1 >> endobj',
    '3 0 obj << /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] /Contents 4 0 R /Resources << /Font << /F1 5 0 R >> >> >> endobj',
    `4 0 obj << /Length ${textOps.length} >> stream\n${textOps}\nendstream endobj`,
    '5 0 obj << /Type /Font /Subtype /Type1 /BaseFont /Helvetica >> endobj',
  ];

  let pdf = '%PDF-1.4\n';
  const offsets: number[] = [0];
  for (const obj of objects) {
    offsets.push(pdf.length);
    pdf += obj + '\n';
  }
  const xrefOffset = pdf.length;
  pdf += `xref\n0 ${objects.length + 1}\n0000000000 65535 f \n`;
  for (let i = 1; i <= objects.length; i++) {
    pdf += `${String(offsets[i]).padStart(10, '0')} 00000 n \n`;
  }
  pdf += `trailer << /Size ${objects.length + 1} /Root 1 0 R >>\nstartxref\n${xrefOffset}\n%%EOF`;
  return new TextEncoder().encode(pdf);
}

/**
 * Generates a real valid DOCX archive so single-tap DOCX viewing and parsing
 * work immediately out of the box.
 */
async function buildSampleDocxBytes(): Promise<Uint8Array> {
  const zip = new JSZip();
  zip.file(
    '[Content_Types].xml',
    `<?xml version="1.0" encoding="UTF-8"?>
    <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
      <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
      <Default Extension="xml" ContentType="application/xml"/>
      <Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
    </Types>`,
  );
  zip.file(
    'word/document.xml',
    `<?xml version="1.0" encoding="UTF-8"?>
    <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
      <w:body>
        <w:p><w:pPr><w:pStyle w:val="Heading1"/></w:pPr><w:r><w:t>Heart Valves &amp; Murmurs Guide</w:t></w:r></w:p>
        <w:p><w:r><w:t>Opening this </w:t></w:r><w:r><w:rPr><w:b/></w:rPr><w:t>DOCX</w:t></w:r><w:r><w:t> attachment happens immediately in a single tap inside RUSH, preserving both the original file and structured blocks.</w:t></w:r></w:p>
        <w:p><w:pPr><w:pStyle w:val="Heading2"/></w:pPr><w:r><w:t>Key Auscultation Sites</w:t></w:r></w:p>
        <w:p><w:pPr><w:numPr><w:ilvl w:val="0"/></w:numPr></w:pPr><w:r><w:t>Aortic: 2nd right intercostal space (ICS)</w:t></w:r></w:p>
        <w:p><w:pPr><w:numPr><w:ilvl w:val="0"/></w:numPr></w:pPr><w:r><w:t>Pulmonic: 2nd left ICS</w:t></w:r></w:p>
        <w:p><w:pPr><w:numPr><w:ilvl w:val="0"/></w:numPr></w:pPr><w:r><w:t>Tricuspid: 4th left sternal border</w:t></w:r></w:p>
        <w:p><w:pPr><w:numPr><w:ilvl w:val="0"/></w:numPr></w:pPr><w:r><w:t>Mitral: 5th left ICS, midclavicular line</w:t></w:r></w:p>
        <w:p><w:pPr><w:pStyle w:val="Heading2"/></w:pPr><w:r><w:t>Common Systolic vs Diastolic Murmurs</w:t></w:r></w:p>
        <w:tbl>
          <w:tr>
            <w:tc><w:p><w:r><w:t>Murmur</w:t></w:r></w:p></w:tc>
            <w:tc><w:p><w:r><w:t>Timing</w:t></w:r></w:p></w:tc>
            <w:tc><w:p><w:r><w:t>Classic Finding</w:t></w:r></w:p></w:tc>
          </w:tr>
          <w:tr>
            <w:tc><w:p><w:r><w:t>Aortic Stenosis</w:t></w:r></w:p></w:tc>
            <w:tc><w:p><w:r><w:t>Systolic</w:t></w:r></w:p></w:tc>
            <w:tc><w:p><w:r><w:t>Crescendo-decrescendo radiating to carotids</w:t></w:r></w:p></w:tc>
          </w:tr>
          <w:tr>
            <w:tc><w:p><w:r><w:t>Mitral Regurgitation</w:t></w:r></w:p></w:tc>
            <w:tc><w:p><w:r><w:t>Systolic</w:t></w:r></w:p></w:tc>
            <w:tc><w:p><w:r><w:t>Holosystolic blowing murmur to axilla</w:t></w:r></w:p></w:tc>
          </w:tr>
          <w:tr>
            <w:tc><w:p><w:r><w:t>Mitral Stenosis</w:t></w:r></w:p></w:tc>
            <w:tc><w:p><w:r><w:t>Diastolic</w:t></w:r></w:p></w:tc>
            <w:tc><w:p><w:r><w:t>Opening snap followed by low rumbling murmur</w:t></w:r></w:p></w:tc>
          </w:tr>
        </w:tbl>
      </w:body>
    </w:document>`,
  );
  return zip.generateAsync({ type: 'uint8array' });
}

function buildSampleDocBytes(): Uint8Array {
  const text = [
    'ECG Rapid Interpretation Reference',
    '',
    '1. Rate Calculation: Divide 300 by the number of large boxes between consecutive R waves.',
    '2. Rhythm Check: Confirm regular R-R intervals and upright P waves in leads I, II, and aVF.',
    '3. PR Interval: Normal range is 120 to 200 ms (3 to 5 small boxes).',
    '4. QRS Duration: Normal narrow complex is under 120 ms (under 3 small boxes).',
    '5. ST Segment: Inspect for elevation or depression across contiguous leads.',
    '6. T Wave: Check polarity, symmetry, and peaked morphology for electrolyte shifts.',
  ].join('\r\n');
  return new TextEncoder().encode(text);
}

export async function createSeedData(): Promise<{
  collection: RushCollection;
  attachments: BinaryAttachmentRecord[];
}> {
  const now = Date.now();
  const day = 86_400_000;

  const pdfBytes = buildMinimalPdfBytes('Cardiac Cycle Summary', [
    'Phase 1: Atrial Systole (P wave) - contributes ~20% of ventricular filling.',
    'Phase 2: Isovolumetric Contraction - AV valves snap shut producing S1.',
    'Phase 3: Rapid Ventricular Ejection - aortic & pulmonic valves open.',
    'Phase 4: Reduced Ejection - T wave repolarization begins.',
    'Phase 5: Isovolumetric Relaxation - semilunar valves close producing S2.',
    'Phase 6: Rapid Passive Filling - AV valves open; S3 may be heard if dilated.',
    'Phase 7: Reduced Filling (Diastasis) - pressure equilibrates across chambers.',
    '',
    'Hemodynamic Equations:',
    '  Cardiac Output (CO) = Heart Rate (HR) x Stroke Volume (SV)',
    '  Mean Arterial Pressure (MAP) = DBP + 1/3 (SBP - DBP)',
    '  Ejection Fraction (EF) = SV / EDV  (normal: 55% - 70%)',
  ]);
  const pdfSha = await sha256Hex(pdfBytes);

  const docxBytes = await buildSampleDocxBytes();
  const docxSha = await sha256Hex(docxBytes);

  const docBytes = buildSampleDocBytes();
  const docSha = await sha256Hex(docBytes);

  const attachments: BinaryAttachmentRecord[] = [
    {
      fileName: 'seed_cardiac_cycle_summary.pdf',
      displayName: 'Cardiac Cycle Summary.pdf',
      mimeType: 'application/pdf',
      bytes: pdfBytes,
    },
    {
      fileName: 'seed_heart_valves_guide.docx',
      displayName: 'Heart Valves & Murmurs Guide.docx',
      mimeType: 'application/vnd.openxmlformats-officedocument.wordprocessingml.document',
      bytes: docxBytes,
    },
    {
      fileName: 'seed_ecg_reference.doc',
      displayName: 'ECG Rapid Reference.doc',
      mimeType: 'application/msword',
      bytes: docBytes,
    },
  ];

  // Long multi-section note designed to make the draggable fast scrollbar immediately valuable
  const longNoteDoc = {
    version: 1,
    blocks: [
      createNoteBlock({ type: 'HEADING', headingLevel: 1, text: 'Cardiovascular Physiology Master Outline' }),
      createNoteBlock({
        type: 'PARAGRAPH',
        text: 'Comprehensive study reference covering **hemodynamics**, *electrical conduction*, pressure-volume loops, and autonomic regulation. Use the draggable scrollbar on the right to jump smoothly across sections.',
      }),
      createNoteBlock({ type: 'HEADING', headingLevel: 2, text: '1. Core Hemodynamic Equations' }),
      createNoteBlock({
        type: 'TABLE',
        tableRows: [
          ['Parameter', 'Formula', 'Normal Range'],
          ['Cardiac Output (CO)', 'HR × SV', '4.0 – 8.0 L/min'],
          ['Mean Arterial Pressure', 'DBP + 1/3 (SBP − DBP)', '70 – 105 mmHg'],
          ['Ejection Fraction (EF)', '(EDV − ESV) / EDV', '55% – 70%'],
          ['Systemic Vascular Resistance', '(MAP − CVP) / CO × 80', '800 – 1200 dyn·s/cm⁵'],
          ['Pulse Pressure', 'SBP − DBP', '30 – 50 mmHg'],
        ],
      }),
      createNoteBlock({ type: 'HEADING', headingLevel: 2, text: '2. Cardiac Action Potential (Ventricular Myocyte)' }),
      createNoteBlock({ type: 'NUMBERED_LIST', text: '**Phase 0 (Upstroke):** Rapid depolarization via voltage-gated fast Na⁺ influx.' }),
      createNoteBlock({ type: 'NUMBERED_LIST', text: '**Phase 1 (Initial Repolarization):** Transient outward K⁺ current (I_to) closes Na⁺ channels.' }),
      createNoteBlock({ type: 'NUMBERED_LIST', text: '**Phase 2 (Plateau):** Sustained L-type Ca²⁺ influx balanced by K⁺ efflux; triggers contraction.' }),
      createNoteBlock({ type: 'NUMBERED_LIST', text: '**Phase 3 (Repolarization):** Ca²⁺ channels inactivate while delayed rectifier K⁺ efflux restores resting potential.' }),
      createNoteBlock({ type: 'NUMBERED_LIST', text: '**Phase 4 (Resting Potential):** Maintained near −90 mV by inward rectifier K⁺ channels and Na⁺/K⁺-ATPase.' }),
      createNoteBlock({
        type: 'BLOCKQUOTE',
        text: 'Clinical pearl: Class IA/IC antiarrhythmics target Phase 0 Na⁺ channels, whereas Class III agents prolong Phase 3 repolarization and QT interval.',
      }),
      createNoteBlock({ type: 'DIVIDER' }),
      createNoteBlock({ type: 'HEADING', headingLevel: 2, text: '3. Pacemaker Cells (SA & AV Nodes)' }),
      createNoteBlock({
        type: 'PARAGRAPH',
        text: 'Unlike ventricular myocytes, nodal cells lack a stable Phase 4 resting potential. They depolarize spontaneously via **funny Na⁺ channels (I_f)**, followed by T-type and L-type Ca²⁺ currents.',
      }),
      createNoteBlock({ type: 'BULLET_LIST', text: '**SA node intrinsic rate:** 60–100 bpm (dominant pacemaker)' }),
      createNoteBlock({ type: 'BULLET_LIST', text: '**AV node intrinsic rate:** 40–60 bpm (conducts with ~120 ms delay)' }),
      createNoteBlock({ type: 'BULLET_LIST', text: '**Purkinje fibers:** 20–40 bpm (fastest conduction velocity ~4 m/s)' }),
      createNoteBlock({ type: 'HEADING', headingLevel: 2, text: '4. Autonomic Regulation' }),
      createNoteBlock({
        type: 'PARAGRAPH',
        text: '**Sympathetic stimulation (β₁ receptors):** Activates Gs protein → increases cAMP → boosts chronotropy (HR), dromotropy (AV conduction), inotropy (contractility), and lusitropy (relaxation speed via phospholamban phosphorylation).',
      }),
      createNoteBlock({
        type: 'PARAGRAPH',
        text: '**Parasympathetic stimulation (M₂ receptors):** Vagus nerve activates Gi protein → decreases cAMP and opens K⁺ channels → slows SA node firing and delays AV conduction.',
      }),
      createNoteBlock({ type: 'HEADING', headingLevel: 2, text: '5. Frank-Starling Mechanism & Afterload' }),
      createNoteBlock({
        type: 'PARAGRAPH',
        text: 'Increased venous return raises left ventricular end-diastolic volume (**preload**), stretching sarcomeres toward optimal overlap and boosting stroke volume. Conversely, elevated aortic pressure (**afterload**) opposes ejection, raising end-systolic volume unless contractility increases.',
      }),
      createNoteBlock({
        type: 'CODE_BLOCK',
        text: 'Laplace Law: Wall Stress (σ) = (P × r) / (2 × h)\n  P = intraventricular pressure\n  r = chamber radius\n  h = ventricular wall thickness',
      }),
      createNoteBlock({ type: 'HEADING', headingLevel: 2, text: '6. Pressure-Volume Loop Shifts' }),
      createNoteBlock({ type: 'BULLET_LIST', text: '**↑ Preload:** Loop shifts right and widens (larger stroke volume).' }),
      createNoteBlock({ type: 'BULLET_LIST', text: '**↑ Afterload:** Loop becomes taller and narrower (higher ESV, smaller SV).' }),
      createNoteBlock({ type: 'BULLET_LIST', text: '**↑ Contractility:** ESPVR slope steepens; loop extends further left (smaller ESV, larger SV).' }),
      createNoteBlock({ type: 'DIVIDER' }),
      createNoteBlock({ type: 'HEADING', headingLevel: 2, text: '7. Microcirculation & Starling Forces' }),
      createNoteBlock({
        type: 'PARAGRAPH',
        text: 'Net capillary fluid exchange follows **J_v = K_f [(P_c − P_i) − σ(π_c − π_i)]**. Edema occurs when hydrostatic pressure rises (heart failure), plasma oncotic pressure falls (nephrotic syndrome, cirrhosis), capillary permeability rises (inflammation), or lymphatic drainage is obstructed.',
      }),
      createNoteBlock({ type: 'HEADING', headingLevel: 2, text: '8. Coronary Blood Flow' }),
      createNoteBlock({
        type: 'PARAGRAPH',
        text: 'The left ventricle receives the majority of its coronary perfusion during **diastole** because high systolic wall stress compresses subendocardial vessels. Local metabolic vasodilators — especially **adenosine** and **nitric oxide** — regulate autoregulation across mean arterial pressures from 60 to 140 mmHg.',
      }),
      createNoteBlock({ type: 'HEADING', headingLevel: 2, text: '9. Quick Self-Check Summary' }),
      createNoteBlock({ type: 'BULLET_LIST', text: 'Which sound marks AV valve closure? **S1** (beginning of systole).' }),
      createNoteBlock({ type: 'BULLET_LIST', text: 'Which sound marks semilunar valve closure? **S2** (beginning of diastole).' }),
      createNoteBlock({ type: 'BULLET_LIST', text: 'Which wave represents atrial depolarization? **P wave**.' }),
      createNoteBlock({ type: 'BULLET_LIST', text: 'What determines pulse pressure most strongly? **Stroke volume** and arterial compliance.' }),
      createNoteBlock({
        type: 'PARAGRAPH',
        text: 'End of outline. All formatting, tables, headings, and attached documents are preserved losslessly inside `.rush` exports.',
      }),
    ],
  };

  const pdfNoteDoc = {
    version: 1,
    blocks: [
      createNoteBlock({
        type: 'DOCUMENT',
        text: 'PDF document preserved in original layout',
        attachmentFileName: 'seed_cardiac_cycle_summary.pdf',
        attachmentDisplayName: 'Cardiac Cycle Summary.pdf',
        attachmentMimeType: 'application/pdf',
        attachmentSizeBytes: pdfBytes.byteLength,
        attachmentSha256: pdfSha,
      }),
    ],
  };

  const docxNoteDoc = {
    version: 1,
    blocks: [
      createNoteBlock({
        type: 'DOCUMENT',
        text: 'DOCX document preserved & extracted below',
        attachmentFileName: 'seed_heart_valves_guide.docx',
        attachmentDisplayName: 'Heart Valves & Murmurs Guide.docx',
        attachmentMimeType: 'application/vnd.openxmlformats-officedocument.wordprocessingml.document',
        attachmentSizeBytes: docxBytes.byteLength,
        attachmentSha256: docxSha,
      }),
    ],
  };

  const docNoteDoc = {
    version: 1,
    blocks: [
      createNoteBlock({
        type: 'DOCUMENT',
        text: 'Word document preserved',
        attachmentFileName: 'seed_ecg_reference.doc',
        attachmentDisplayName: 'ECG Rapid Reference.doc',
        attachmentMimeType: 'application/msword',
        attachmentSizeBytes: docBytes.byteLength,
        attachmentSha256: docSha,
      }),
    ],
  };

  const collection: RushCollection = {
    categories: [
      {
        id: 'cat-med',
        name: 'Medical Sciences',
        parentCategoryId: null,
        description: 'Pre-clinical and clinical study categories',
        colorHex: '#A53860',
        sortOrder: 0,
        createdAt: now - 10 * day,
        updatedAt: now - 10 * day,
        deletedAt: null,
      },
      {
        id: 'cat-cardio',
        name: 'Cardiology',
        parentCategoryId: 'cat-med',
        description: 'Physiology, hemodynamics, and ECG',
        colorHex: '#DA627D',
        sortOrder: 1,
        createdAt: now - 9 * day,
        updatedAt: now - 9 * day,
        deletedAt: null,
      },
      {
        id: 'cat-neuro',
        name: 'Neuroanatomy',
        parentCategoryId: 'cat-med',
        description: 'Cranial nerves, tracts, and brainstem',
        colorHex: '#7B2CBF',
        sortOrder: 2,
        createdAt: now - 8 * day,
        updatedAt: now - 8 * day,
        deletedAt: null,
      },
    ],
    decks: [
      {
        id: 'deck-cardio',
        title: 'Cardiology Essentials',
        description: 'Core physiology, cardiac cycle, murmurs, and antiarrhythmic mechanisms.',
        categoryId: 'cat-cardio',
        parentDeckId: null,
        isMainDeck: true,
        coverIcon: 'heart',
        sourceType: 'LOCAL',
        sourceUrl: null,
        isPinned: true,
        isFavorite: true,
        isArchived: false,
        sortOrder: 0,
        createdAt: now - 8 * day,
        updatedAt: now - day,
        lastStudiedAt: now - 3_600_000,
        deletedAt: null,
      },
      {
        id: 'deck-neuro',
        title: 'Neuroanatomy Pathways',
        description: 'Major ascending/descending tracts and cranial nerve reflexes.',
        categoryId: 'cat-neuro',
        parentDeckId: null,
        isMainDeck: true,
        coverIcon: 'brain',
        sourceType: 'LOCAL',
        sourceUrl: null,
        isPinned: false,
        isFavorite: false,
        isArchived: false,
        sortOrder: 1,
        createdAt: now - 6 * day,
        updatedAt: now - 2 * day,
        lastStudiedAt: now - 2 * day,
        deletedAt: null,
      },
    ],
    cards: [
      {
        id: 'c-1',
        deckId: 'deck-cardio',
        front: 'Which equation calculates Cardiac Output?',
        back: 'CO = Heart Rate × Stroke Volume',
        notes: 'Normal adult resting range is 4.0–8.0 L/min.',
        categoryId: 'cat-cardio',
        cardType: 'BASIC',
        typeMetadataJson: null,
        isFavorite: true,
        cramDifficulty: 'EASY',
        cramReviewCount: 3,
        lastCramStudiedAt: now - day,
        status: 'REVIEW',
        difficulty: 4.1,
        stability: 14,
        intervalDays: 12,
        previousIntervalDays: 5,
        learningStepIndex: 0,
        reviewCount: 6,
        correctCount: 6,
        lapses: 0,
        lastReviewedAt: now - day,
        dueAt: now + 3 * day,
        sortOrder: 0,
        createdAt: now - 7 * day,
        updatedAt: now - day,
        deletedAt: null,
      },
      {
        id: 'c-2',
        deckId: 'deck-cardio',
        front: 'The {{c1::SA node::pacemaker}} normally fires at {{c2::60–100 bpm}} and determines sinus rhythm.',
        back: 'Located in the superior posterolateral wall of the right atrium.',
        notes: 'Supplied primarily by the right coronary artery in ~60% of people.',
        categoryId: 'cat-cardio',
        cardType: 'CLOZE',
        typeMetadataJson: null,
        isFavorite: false,
        cramDifficulty: 'MODERATE',
        cramReviewCount: 2,
        lastCramStudiedAt: now - day,
        status: 'LEARNING',
        difficulty: 5.2,
        stability: 2.1,
        intervalDays: 1,
        previousIntervalDays: 0,
        learningStepIndex: 1,
        reviewCount: 3,
        correctCount: 2,
        lapses: 1,
        lastReviewedAt: now - 2 * day,
        dueAt: now - 1000,
        sortOrder: 1,
        createdAt: now - 7 * day,
        updatedAt: now - day,
        deletedAt: null,
      },
      {
        id: 'c-3',
        deckId: 'deck-cardio',
        front: 'During which phase of the ventricular action potential does the rapid upstroke occur?',
        back: 'A. Phase 0 (fast Na⁺ influx)',
        notes: 'Class I antiarrhythmics directly block fast voltage-gated Na⁺ channels.',
        categoryId: 'cat-cardio',
        cardType: 'MULTIPLE_CHOICE',
        typeMetadataJson: JSON.stringify({
          manualOverride: true,
          mcq: {
            question: 'During which phase of the ventricular action potential does the rapid upstroke occur?',
            choices: [
              { label: 'A', text: 'Phase 0 — fast voltage-gated Na⁺ influx' },
              { label: 'B', text: 'Phase 2 — L-type Ca²⁺ plateau' },
              { label: 'C', text: 'Phase 3 — delayed rectifier K⁺ efflux' },
              { label: 'D', text: 'Phase 4 — funny Na⁺ current' },
            ],
            correctLabel: 'A',
            rationale: 'Opening of fast Na⁺ channels drives the steep depolarization of Phase 0 in non-nodal ventricular myocytes.',
          },
        }),
        isFavorite: true,
        cramDifficulty: 'DIFFICULT',
        cramReviewCount: 4,
        lastCramStudiedAt: now - 3_600_000,
        status: 'REVIEW',
        difficulty: 6.4,
        stability: 3.5,
        intervalDays: 3,
        previousIntervalDays: 1,
        learningStepIndex: 0,
        reviewCount: 5,
        correctCount: 3,
        lapses: 2,
        lastReviewedAt: now - 3_600_000,
        dueAt: now - 5000,
        sortOrder: 2,
        createdAt: now - 7 * day,
        updatedAt: now - 3_600_000,
        deletedAt: null,
      },
      {
        id: 'c-4',
        deckId: 'deck-cardio',
        front: 'Which valve closure produces the first heart sound (S1)?',
        back: 'B. Mitral and tricuspid (AV) valves',
        notes: 'Marks the onset of ventricular systole.',
        categoryId: 'cat-cardio',
        cardType: 'MULTIPLE_CHOICE',
        typeMetadataJson: JSON.stringify({
          manualOverride: true,
          mcq: {
            question: 'Which valve closure produces the first heart sound (S1)?',
            choices: [
              { label: 'A', text: 'Aortic and pulmonic valves' },
              { label: 'B', text: 'Mitral and tricuspid (AV) valves' },
              { label: 'C', text: 'Eustachian and Thebesian valves' },
              { label: 'D', text: 'Mitral and aortic valves' },
            ],
            correctLabel: 'B',
            rationale: 'S1 is generated when rising ventricular pressure snaps both AV valves shut during isovolumetric contraction.',
          },
        }),
        isFavorite: false,
        cramDifficulty: 'EASY',
        cramReviewCount: 1,
        lastCramStudiedAt: null,
        status: 'NEW',
        difficulty: 5.0,
        stability: 0,
        intervalDays: 0,
        previousIntervalDays: 0,
        learningStepIndex: 0,
        reviewCount: 0,
        correctCount: 0,
        lapses: 0,
        lastReviewedAt: null,
        dueAt: null,
        sortOrder: 3,
        createdAt: now - 6 * day,
        updatedAt: now - 6 * day,
        deletedAt: null,
      },
      {
        id: 'c-5',
        deckId: 'deck-neuro',
        front: 'The {{c1::corticospinal tract}} decussates at the {{c2::pyramidal decussation}} in the caudal medulla.',
        back: 'Mediates voluntary motor control of contralateral limbs.',
        notes: 'Upper motor neuron lesion signs: hyperreflexia, Babinski sign, spasticity.',
        categoryId: 'cat-neuro',
        cardType: 'CLOZE',
        typeMetadataJson: null,
        isFavorite: false,
        cramDifficulty: 'NONE',
        cramReviewCount: 0,
        lastCramStudiedAt: null,
        status: 'NEW',
        difficulty: 5.0,
        stability: 0,
        intervalDays: 0,
        previousIntervalDays: 0,
        learningStepIndex: 0,
        reviewCount: 0,
        correctCount: 0,
        lapses: 0,
        lastReviewedAt: null,
        dueAt: null,
        sortOrder: 0,
        createdAt: now - 5 * day,
        updatedAt: now - 5 * day,
        deletedAt: null,
      },
      {
        id: 'c-6',
        deckId: 'deck-neuro',
        front: 'Which cranial nerve mediates the afferent limb of the corneal blink reflex?',
        back: 'CN V1 (Ophthalmic division of Trigeminal nerve)',
        notes: 'Efferent limb is CN VII (Facial nerve).',
        categoryId: 'cat-neuro',
        cardType: 'BASIC',
        typeMetadataJson: null,
        isFavorite: false,
        cramDifficulty: 'NONE',
        cramReviewCount: 0,
        lastCramStudiedAt: null,
        status: 'NEW',
        difficulty: 5.0,
        stability: 0,
        intervalDays: 0,
        previousIntervalDays: 0,
        learningStepIndex: 0,
        reviewCount: 0,
        correctCount: 0,
        lapses: 0,
        lastReviewedAt: null,
        dueAt: null,
        sortOrder: 1,
        createdAt: now - 5 * day,
        updatedAt: now - 5 * day,
        deletedAt: null,
      },
    ],
    cardImages: [],
    reviewHistory: [
      {
        id: 'rh-seed-1',
        cardId: 'c-1',
        deckId: 'deck-cardio',
        rating: 'GOOD',
        previousIntervalDays: 5,
        newIntervalDays: 12,
        dueAt: now + 3 * day,
        difficultyAfter: 4.1,
        stabilityAfter: 14,
        reviewedAt: now - day,
        sessionId: 'seed-session-1',
        durationMs: 4100,
        deletedAt: null,
        reviewType: 'SCHEDULED',
        schedulerVersion: DEFAULT_SCHEDULER_VERSION,
        parameterSetId: DEFAULT_PARAMETER_SET_ID,
      },
      {
        id: 'rh-seed-2',
        cardId: 'c-3',
        deckId: 'deck-cardio',
        rating: 'HARD',
        previousIntervalDays: 1,
        newIntervalDays: 3,
        dueAt: now - 5000,
        difficultyAfter: 6.4,
        stabilityAfter: 3.5,
        reviewedAt: now - 3_600_000,
        sessionId: 'seed-session-2',
        durationMs: 8200,
        deletedAt: null,
        reviewType: 'SCHEDULED',
        schedulerVersion: DEFAULT_SCHEDULER_VERSION,
        parameterSetId: DEFAULT_PARAMETER_SET_ID,
      },
    ],
    deckNotes: [
      {
        id: 'note-pdf-1',
        deckId: 'deck-cardio',
        title: 'Cardiac Cycle Summary',
        contentJson: encodeNoteDocument(pdfNoteDoc),
        plainTextPreview: buildPlainTextPreview(pdfNoteDoc),
        contentHash: await computeNoteContentHash('Cardiac Cycle Summary', pdfNoteDoc),
        sortOrder: 0,
        createdAt: now - 4 * day,
        updatedAt: now - day,
        deletedAt: null,
      },
      {
        id: 'note-docx-1',
        deckId: 'deck-cardio',
        title: 'Heart Valves & Murmurs Guide',
        contentJson: encodeNoteDocument(docxNoteDoc),
        plainTextPreview: buildPlainTextPreview(docxNoteDoc),
        contentHash: await computeNoteContentHash('Heart Valves & Murmurs Guide', docxNoteDoc),
        sortOrder: 1,
        createdAt: now - 3 * day,
        updatedAt: now - 12 * 3_600_000,
        deletedAt: null,
      },
      {
        id: 'note-doc-1',
        deckId: 'deck-cardio',
        title: 'ECG Rapid Reference',
        contentJson: encodeNoteDocument(docNoteDoc),
        plainTextPreview: buildPlainTextPreview(docNoteDoc),
        contentHash: await computeNoteContentHash('ECG Rapid Reference', docNoteDoc),
        sortOrder: 2,
        createdAt: now - 2 * day,
        updatedAt: now - 8 * 3_600_000,
        deletedAt: null,
      },
      {
        id: 'note-long-1',
        deckId: 'deck-cardio',
        title: 'Cardiovascular Physiology Master Outline',
        contentJson: encodeNoteDocument(longNoteDoc),
        plainTextPreview: buildPlainTextPreview(longNoteDoc),
        contentHash: await computeNoteContentHash('Cardiovascular Physiology Master Outline', longNoteDoc),
        sortOrder: 3,
        createdAt: now - 5 * day,
        updatedAt: now - 3_600_000,
        deletedAt: null,
      },
    ],
    settings: {
      themeKey: 'dark_glassy_gloss',
      timerEnabled: false,
      timerSeconds: 30,
      lastDiagnosticAt: null,
    },
    fsrsParameterSets: [createDefaultFsrsParameterSet(now)],
  };

  return { collection, attachments };
}
