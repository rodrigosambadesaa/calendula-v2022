/*
 *    Calendula - An assistant for personal medication management.
 *    Copyright (C) 2014-2018 CiTIUS - University of Santiago de Compostela
 *
 *    Calendula is free software; you can redistribute it and/or modify
 *    it under the terms of the GNU General Public License as published by
 *    the Free Software Foundation; either version 3 of the License, or
 *    (at your option) any later version.
 *
 *    This program is distributed in the hope that it will be useful,
 *    but WITHOUT ANY WARRANTY; without even the implied warranty of
 *    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *    GNU General Public License for more details.
 *
 *    You should have received a copy of the GNU General Public License
 *    along with this software.  If not, see <http://www.gnu.org/licenses/>.
 */

package es.usc.citius.servando.calendula.drugdb;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;

import com.j256.ormlite.misc.TransactionManager;
import com.j256.ormlite.support.ConnectionSource;

import org.greenrobot.eventbus.EventBus;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.util.Locale;
import java.util.concurrent.Callable;

import es.usc.citius.servando.calendula.database.DB;
import es.usc.citius.servando.calendula.drugdb.model.persistence.Prescription;
import es.usc.citius.servando.calendula.events.PersistenceEvents;
import es.usc.citius.servando.calendula.persistence.Presentation;
import es.usc.citius.servando.calendula.util.LogUtil;
import es.usc.citius.servando.calendula.util.ZipUtil;

public class AEMPSPrescriptionDBMgr extends PrescriptionDBMgr {

    public static final String PROSPECT_URL = "https://www.aemps.gob.es/cima/dochtml/p/#ID#/Prospecto_#ID#.html";
    private static final String TAG = "AEMPSPrescriptionDBMgr";

    @Override
    public String getProspectURL(Prescription p) {
        return PROSPECT_URL.replace("#ID#", p.getPID());
    }

    @Override
    public Presentation expectedPresentation(Prescription p) {
        if (p == null) {
            return Presentation.UNKNOWN;
        }
        // try to get presentation directly from database
        final Presentation presentation = expectedPresentation(p.getPresentationForm());
        if (!presentation.equals(Presentation.UNKNOWN)) {
            return presentation;
        }
        // if not successful, try to infer it from the name/content
        return expectedPresentation(p.getName(), p.getContent());
    }

    @Override
    public Presentation expectedPresentation(String name, String content) {

        final String safeName = name != null ? name : "";
        final String safeContent = content != null ? content : "";
        final String n = (safeName + " " + safeContent).toLowerCase(Locale.ROOT);
        if (n.contains("comprimidos")) {
            return Presentation.PILLS;
        } else if (n.contains("capsulas") || n.contains("cápsulas")) {
            return Presentation.CAPSULES;
        } else if (n.contains("inhala")) {
            return Presentation.INHALER;
        } else if (n.contains("viales") && (n.contains("oral") || n.contains("bebible"))) {
            return Presentation.VIAL;
        } else if (n.contains("viales") || n.contains("jeringa") || n.contains("perfusi") || n.contains("inyectable")) {
            return Presentation.INJECTIONS;
        } else if (n.contains("gotas") || n.contains("colirio")) {
            return Presentation.DROPS;
        } else if (n.contains("sobres")) {
            return Presentation.EFFERVESCENT;
        } else if (n.contains("tubo") || n.contains("crema") || n.contains("pomada")) {
            return Presentation.POMADE;
        } else if (n.contains("pulverizacion nasal") || n.contains("pulverización nasal") || n.contains("spray")) {
            return Presentation.SPRAY;
        } else if (n.contains("jarabe") || n.contains("frasco")) {
            return Presentation.SYRUP;
        } else if (n.contains("parche")) {
            return Presentation.PATCHES;
        } else if (n.contains("suspension oral") || n.contains("suspensión oral")) {
            if (n.contains("polvo") || n.contains("granulado")) {
                return Presentation.POWDER;
            }
            return Presentation.SYRUP;
        }

        return Presentation.UNKNOWN;
    }

    @Override
    public String shortName(Prescription p) {
        if (p == null || p.getName() == null) {
            return null;
        }
        final String originalName = p.getName();
        final String rawDose = p.getDose();
        if (rawDose == null || rawDose.trim().isEmpty()) {
            return originalName;
        }

        final String[] doseParts = rawDose.trim().split("\\s+", 2);
        // A bare number is not sufficient evidence of a dose: it can be part
        // of a medicine's name. Require a matching unit before shortening.
        if (doseParts.length != 2 || !doseParts[0].matches("[0-9]+([.,][0-9]+)?")) {
            return originalName;
        }
        final String doseToken = doseParts[0];
        final String doseUnit = doseParts[1].split("\\s+", 2)[0];
        // Do not treat an incomplete, whitespace-separated concentration unit
        // as a simple dose. Preserve the full name when the unit is ambiguous.
        if (doseParts[1].substring(doseUnit.length()).trim().startsWith("/")) {
            return originalName;
        }
        // The numeric part of a dose may also occur inside a brand or a
        // different strength (e.g. B12 with dose "12 mg", or 100 mg when the
        // selected dose is "10 mg"). Never truncate at such substrings.
        int index = originalName.indexOf(doseToken);
        while (index >= 0) {
            final int end = index + doseToken.length();
            boolean leftBoundary = index == 0
                    || !Character.isLetterOrDigit(originalName.charAt(index - 1));
            boolean rightBoundary = end == originalName.length()
                    || !Character.isDigit(originalName.charAt(end));
            // "1" must not match the beginning of a decimal strength "1.5".
            boolean decimalContinuation = end + 1 < originalName.length()
                    && (originalName.charAt(end) == '.'
                            || originalName.charAt(end) == ',')
                    && Character.isDigit(originalName.charAt(end + 1));
            // Likewise, "5" is not a standalone dose in "1.5" or "1,5".
            boolean decimalPrefix = index >= 2
                    && (originalName.charAt(index - 1) == '.'
                            || originalName.charAt(index - 1) == ',')
                    && Character.isDigit(originalName.charAt(index - 2));
            int unitStart = end;
            while (unitStart < originalName.length()
                    && Character.isWhitespace(originalName.charAt(unitStart))) {
                unitStart++;
            }
            final int unitEnd = unitStart + doseUnit.length();
            // Whitespace around a slash does not turn a concentration into a
            // standalone strength. Also reject a number in its denominator.
            int afterUnit = unitEnd;
            while (afterUnit < originalName.length()
                    && (Character.isWhitespace(originalName.charAt(afterUnit))
                        || Character.isSpaceChar(originalName.charAt(afterUnit)))) {
                afterUnit++;
            }
            int beforeDose = index - 1;
            while (beforeDose >= 0
                    && (Character.isWhitespace(originalName.charAt(beforeDose))
                        || Character.isSpaceChar(originalName.charAt(beforeDose)))) {
                beforeDose--;
            }
            boolean concentrationContinuation = afterUnit < originalName.length()
                    && originalName.charAt(afterUnit) == '/';
            boolean concentrationDenominator = beforeDose >= 0
                    && originalName.charAt(beforeDose) == '/';
            // Do not mistake "5FU", "5 PLUS", or 5 mg/ml for 5 mg.
            // Compact spellings such as 5mg remain supported.
            boolean matchingUnit = unitEnd <= originalName.length()
                    && originalName.regionMatches(true, unitStart, doseUnit, 0, doseUnit.length())
                    && (unitEnd == originalName.length()
                        || (!Character.isLetterOrDigit(originalName.charAt(unitEnd))
                            && originalName.charAt(unitEnd) != '/'
                            && originalName.charAt(unitEnd) != 'µ'
                            && originalName.charAt(unitEnd) != 'μ'));
            if (index > 0 && leftBoundary && rightBoundary && matchingUnit
                    && !decimalContinuation && !decimalPrefix
                    && !concentrationContinuation && !concentrationDenominator) {
                String displayName = originalName.substring(0, index).trim();
                if (!displayName.isEmpty()) {
                    return displayName;
                }
            }
            index = originalName.indexOf(doseToken, index + doseToken.length());
        }
        return originalName;
    }

    @Override
    public void setup(final Context ctx, final String downloadPath, final SetupProgressListener l) throws Exception {

        final ConnectionSource connection = DB.helper().getConnectionSource();
        final File downloadFile = new File(downloadPath);
        final File baseDirectory = downloadFile.getParentFile();
        if (baseDirectory == null) {
            throw new IllegalArgumentException("Database download has no parent directory");
        }
        final File uncompressedFile = new File(baseDirectory, "AEMPS.sql");

        LogUtil.d(TAG, "setup: uncompressing downloaded database");
        // The archive must itself contain the expected SQL payload.
        // Never reuse a leftover AEMPS.sql or accept unrelated ZIP entries.
        ZipUtil.unzipRequiredFile(downloadFile, baseDirectory, "AEMPS.sql");

        TransactionManager.callInTransaction(connection, new Callable<Object>() {
            @Override
            public Object call() throws Exception {

                BufferedReader br = null;

                try {
                    DBRegistry.instance().clear();

                    String line;
                    int progressUpdateBy;
                    int lines = 0;
                    int i = 0;

                    br = new BufferedReader(new InputStreamReader(
                            new FileInputStream(uncompressedFile), "UTF-8"));
                    // count file lines (for progress updating)
                    while (br.readLine() != null) {
                        lines++;
                    }
                    br.close();

                    if (lines > 0) {
                        progressUpdateBy = lines / 20;
                        updateProgress(l, 0);

                        LogUtil.d(TAG, "call: reading extracted AEMPS database");
                        br = new BufferedReader(new InputStreamReader(
                                new FileInputStream(uncompressedFile), "UTF-8"));

                        SQLiteDatabase database = DB.helper().getWritableDatabase();
                        while ((line = br.readLine()) != null) {
                            if (l != null && progressUpdateBy != 0 && i % progressUpdateBy == 0) {
                                int progress = (int) (((float) i / lines) * 100);
                                updateProgress(l, progress);
                            }
                            // exec line content as raw sql
                            database.execSQL(line);
                            i++;
                        }
                    } else {
                        LogUtil.e(TAG, "setup: database file is empty");
                        throw new IllegalArgumentException("Database file is empty");
                    }
                } finally {
                    if (br != null) {
                        br.close();
                    }
                }
                return null;
            }
        });

        EventBus.getDefault().post(new PersistenceEvents.DatabaseInstalledEvent());

        LogUtil.d(TAG, "setup: cleaning up...");
        try {
            boolean delete = downloadFile.delete();
            if (!delete) {
                LogUtil.i(TAG, "setup: couldn't delete downloaded database");
            }
            delete = uncompressedFile.delete();
            if (!delete) {
                LogUtil.i(TAG, "setup: couldn't delete extracted database");
            }
        } catch (Exception e) {
            LogUtil.e(TAG, "setup: couldn't finish cleanup: ", e);
        }
    }

    private Presentation expectedPresentation(final String presentationFormId) {
        if (presentationFormId == null) {
            return Presentation.UNKNOWN;
        }

        switch (presentationFormId) {
            case "4": // Capsula
            case "5": // Capsula liberacion modificada
                return Presentation.CAPSULES;

            case "10": // Comprimido
            case "11": // Comprimido bucal / Para chupar
            case "12": // Comprimido bucodispersable / Liotab
            case "13": // Comprimido efervescente
            case "14": // Comprimido liberacion modificada
            case "15": // Comprimido masticable
            case "16": // Comprimido sublingual
                return Presentation.PILLS;

            case "44": // Solución / Suspensión oral efervescente
                return Presentation.EFFERVESCENT;

            case "45": // Polvo / Granulado liberación modificada
                return Presentation.POWDER;

            case "18": // Crema
                return Presentation.CREAM;

            case "23": // Emulsion
            case "24": // Gel
            case "25": // Gel oftalmico
            case "26": // Gel / Pasta / Liquido bucal
            case "43": // Pasta
            case "47": // Pomada
            case "48": // Pomada oftalmica
            case "71": // Pomada oftalmica / otica
                return Presentation.POMADE;

            case "32": // Inhalación endotraqueopulmonar
            case "33": // Inhalacion pulmonar
                return Presentation.INHALER;

            case "34": // Inyectable
            case "35": // Inyectable perfusion
            case "61": // Jeringa precargada
                return Presentation.INJECTIONS;

            case "42": // Parche transdermico
                return Presentation.PATCHES;

            case "53": // Producto uso nasal
                return Presentation.SPRAY;

            case "93": // Solución / suspensión oral
                return Presentation.VIAL;

        }
        return Presentation.UNKNOWN;
    }

    private void updateProgress(SetupProgressListener l, int progress) {
        if (l != null) l.onProgressUpdate(progress);
    }
}
