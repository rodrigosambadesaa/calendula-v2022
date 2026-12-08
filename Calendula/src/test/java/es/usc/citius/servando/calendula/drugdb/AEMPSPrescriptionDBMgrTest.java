/*
 * Calendula - An assistant for personal medication management.
 * Copyright (C) 2014-2018 CiTIUS - University of Santiago de Compostela
 *
 * This file is distributed under the GNU General Public License v3.0 or later.
 */
package es.usc.citius.servando.calendula.drugdb;

import org.junit.Test;

import java.util.Locale;

import es.usc.citius.servando.calendula.drugdb.model.persistence.Prescription;
import es.usc.citius.servando.calendula.persistence.Presentation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class AEMPSPrescriptionDBMgrTest {

    private final AEMPSPrescriptionDBMgr manager = new AEMPSPrescriptionDBMgr();

    @Test
    public void prospectIdentifierIsNeverInterpretedAsRegexReplacement() {
        Prescription prescription = new Prescription();
        prescription.setPID("123$2");
        assertEquals(
                "https://www.aemps.gob.es/cima/dochtml/p/123$2/Prospecto_123$2.html",
                manager.getProspectURL(prescription));
    }

    @Test
    public void liquidOralSuspensionMapsToSyrup() {
        assertEquals(
                Presentation.SYRUP,
                manager.expectedPresentation("suspensión oral", "lista para administrar"));
    }

    @Test
    public void oralSuspensionPowderMapsToPowder() {
        assertEquals(
                Presentation.POWDER,
                manager.expectedPresentation("suspensión oral", "polvo para reconstituir"));
    }

    @Test
    public void oralSuspensionGranulesMapToPowder() {
        assertEquals(
                Presentation.POWDER,
                manager.expectedPresentation("suspension oral", "granulado para reconstituir"));
    }

    @Test
    public void sachetsKeepExistingEffervescentClassification() {
        assertEquals(
                Presentation.EFFERVESCENT,
                manager.expectedPresentation("suspensión oral en sobres", "granulado"));
    }

    @Test
    public void nullNameAndContentReturnUnknown() {
        assertEquals(Presentation.UNKNOWN, manager.expectedPresentation(null, null));
    }

    @Test
    public void missingPresentationFormFallsBackToTextInference() {
        Prescription prescription = new Prescription();
        prescription.setPresentationForm(null);
        prescription.setName("Medicamento en comprimidos");
        prescription.setContent("");

        assertEquals(Presentation.PILLS, manager.expectedPresentation(prescription));
    }

    @Test
    public void inferenceDoesNotDependOnDefaultLocale() {
        Locale original = Locale.getDefault();
        try {
            Locale.setDefault(new Locale("tr", "TR"));
            assertEquals(
                    Presentation.INJECTIONS,
                    manager.expectedPresentation("INYECTABLE", null));
        } finally {
            Locale.setDefault(original);
        }
    }

    @Test
    public void shortNameHandlesMissingDose() {
        Prescription prescription = new Prescription();
        prescription.setName("Medicamento de prueba");
        prescription.setDose(null);

        assertEquals("Medicamento de prueba", manager.shortName(prescription));
    }

    @Test
    public void shortNameDoesNotCutBrandContainingDoseDigits() {
        Prescription prescription = new Prescription();
        prescription.setName("VITAMINA B12 COMPLEJO");
        prescription.setDose("12 mg");
        assertEquals("VITAMINA B12 COMPLEJO", manager.shortName(prescription));
    }

    @Test
    public void shortNameDoesNotConfuseTenWithHundredMilligrams() {
        Prescription prescription = new Prescription();
        prescription.setName("MEDICAMENTO 100 MG");
        prescription.setDose("10 mg");
        assertEquals("MEDICAMENTO 100 MG", manager.shortName(prescription));
    }

    @Test
    public void shortNameTruncatesAtActualDoseAfterBrand() {
        Prescription prescription = new Prescription();
        prescription.setName("VITAMINA B12 12 MG COMPRIMIDOS");
        prescription.setDose("12 mg");
        assertEquals("VITAMINA B12", manager.shortName(prescription));
    }

    @Test
    public void shortNameAcceptsDoseWithoutSpaceBeforeUnit() {
        Prescription prescription = new Prescription();
        prescription.setName("MEDICAMENTO 5mg comprimidos");
        prescription.setDose("5 mg");
        assertEquals("MEDICAMENTO", manager.shortName(prescription));
    }

    @Test
    public void shortNameRejectsDecimalPrefixAndEmptyBrand() {
        Prescription prescription = new Prescription();
        prescription.setName("PRODUCTO 1.5 MG");
        prescription.setDose("1 mg");
        assertEquals("PRODUCTO 1.5 MG", manager.shortName(prescription));

        prescription.setName("10 MG COMPRIMIDOS");
        prescription.setDose("10 mg");
        assertEquals("10 MG COMPRIMIDOS", manager.shortName(prescription));
    }

    @Test
    public void shortNameRejectsFractionalSuffixButFindsLaterStandaloneDose() {
        Prescription prescription = new Prescription();
        prescription.setDose("5 mg");
        prescription.setName("PRODUCTO 1.5 MG");
        assertEquals("PRODUCTO 1.5 MG", manager.shortName(prescription));
        prescription.setName("PRODUCTO 1,5 MG");
        assertEquals("PRODUCTO 1,5 MG", manager.shortName(prescription));
        prescription.setName("PRODUCTO 1,5 5 MG");
        assertEquals("PRODUCTO 1,5", manager.shortName(prescription));
    }

    @Test
    public void shortNameDoesNotConfuseDoseInAlphaNumericIdentifier() {
        Prescription prescription = new Prescription();
        prescription.setName("SERIE N5 COMPUESTO");
        prescription.setDose("5 mg");
        assertEquals("SERIE N5 COMPUESTO", manager.shortName(prescription));
    }

    @Test
    public void shortNameRequiresMatchingUnitBeforeRemovingStrength() {
        Prescription prescription = new Prescription();
        prescription.setDose("5 mg");
        for (String name : new String[]{
                "PRODUCTO 5FU", "PRODUCTO 5 PLUS", "PRODUCTO 5",
                "PRODUCTO 5 MG/ML", "PRODUCTO 5 MGC"
        }) {
            prescription.setName(name);
            assertEquals(name, manager.shortName(prescription));
        }
        prescription.setName("PRODUCTO 5FU 5 MG COMPRIMIDOS");
        assertEquals("PRODUCTO 5FU", manager.shortName(prescription));
    }

    @Test
    public void shortNamePreservesConcentrationWithWhitespaceAroundSlash() {
        Prescription prescription = new Prescription();
        prescription.setDose("5 mg");
        for (String name : new String[]{
                "PRODUCTO 5 MG / ML", "PRODUCTO 5 MG/ ML",
                "PRODUCTO 5 MG\t/ML", "PRODUCTO 5 MG\u00a0/ML",
                "PRODUCTO 5 MG / 1 ML"
        }) {
            prescription.setName(name);
            assertEquals(name, manager.shortName(prescription));
        }
        prescription.setName("PRODUCTO 5 MG COMPRIMIDOS");
        assertEquals("PRODUCTO", manager.shortName(prescription));
        prescription.setDose("5 mg / ml");
        prescription.setName("PRODUCTO 5 MG COMPRIMIDOS");
        assertEquals("PRODUCTO 5 MG COMPRIMIDOS", manager.shortName(prescription));
    }

    @Test
    public void shortNameDoesNotTreatConcentrationDenominatorAsStandaloneDose() {
        Prescription prescription = new Prescription();
        prescription.setDose("5 ml");
        for (String name : new String[]{
                "PRODUCTO 10 MG/5 ML", "PRODUCTO 10 MG / 5 ML"
        }) {
            prescription.setName(name);
            assertEquals(name, manager.shortName(prescription));
        }
    }

    @Test
    public void shortNamePreservesAmbiguousDoseWithoutUnit() {
        Prescription prescription = new Prescription();
        prescription.setDose("5");
        prescription.setName("PRODUCTO 5 PLUS");
        assertEquals("PRODUCTO 5 PLUS", manager.shortName(prescription));
    }

    @Test
    public void shortNameHandlesMissingPrescription() {
        assertNull(manager.shortName(null));
    }
}
