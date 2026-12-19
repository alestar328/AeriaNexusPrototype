package com.delta.aeria_nexus_prototype.ui.textos

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.delta.aeria_nexus_prototype.R
import com.delta.aeria_nexus_prototype.data.model.IncidentStatus
import com.delta.aeria_nexus_prototype.data.model.Priority
import com.delta.aeria_nexus_prototype.data.model.SyncState
import com.delta.aeria_nexus_prototype.data.model.EvidenceSource
import com.delta.aeria_nexus_prototype.data.model.ConfidenceLevel
import com.delta.aeria_nexus_prototype.data.model.EvidenceClass
import com.delta.aeria_nexus_prototype.data.model.ReportEvidenceStatus
import com.delta.aeria_nexus_prototype.feature.incidentlist.StatusFilter
import com.delta.aeria_nexus_prototype.feature.rmsform.RmsStep

/*
 * Lo que se ve en pantalla de cada enum, en el idioma del aparato. El `label` de los enums
 * se queda en ingles porque viaja a Nexus (manifiesto, subida) y queda en los registros.
 */

@Composable
fun IncidentStatus.texto(): String = stringResource(
    when (this) {
        IncidentStatus.ACTIVE -> R.string.e_incident_status_active
        IncidentStatus.DRAFT -> R.string.e_incident_status_draft
        IncidentStatus.NEEDS_REVIEW -> R.string.e_incident_status_needs_review
        IncidentStatus.SUBMITTED -> R.string.e_incident_status_submitted
        IncidentStatus.COMPLETED -> R.string.e_incident_status_completed
    },
)

@Composable
fun Priority.texto(): String = stringResource(
    when (this) {
        Priority.LOW -> R.string.e_priority_low
        Priority.MEDIUM -> R.string.e_priority_medium
        Priority.HIGH -> R.string.e_priority_high
        Priority.CRITICAL -> R.string.e_priority_critical
    },
)

@Composable
fun SyncState.texto(): String = stringResource(
    when (this) {
        SyncState.LOCAL_ONLY -> R.string.e_sync_state_local_only
        SyncState.PENDING_SYNC -> R.string.e_sync_state_pending_sync
        SyncState.SYNCING -> R.string.e_sync_state_syncing
        SyncState.VERIFIED -> R.string.e_sync_state_verified
        SyncState.FAILED -> R.string.e_sync_state_failed
        SyncState.REJECTED -> R.string.e_sync_state_rejected
    },
)

@Composable
fun EvidenceSource.texto(): String = stringResource(
    when (this) {
        EvidenceSource.FALCON_LENS -> R.string.e_evidence_source_falcon_lens
        EvidenceSource.FALCON_CORE -> R.string.e_evidence_source_falcon_core
        EvidenceSource.PHONE -> R.string.e_evidence_source_phone
    },
)

@Composable
fun ConfidenceLevel.texto(): String = stringResource(
    when (this) {
        ConfidenceLevel.HIGH -> R.string.e_confidence_level_high
        ConfidenceLevel.MEDIUM -> R.string.e_confidence_level_medium
        ConfidenceLevel.LOW -> R.string.e_confidence_level_low
    },
)

@Composable
fun EvidenceClass.texto(): String = stringResource(
    when (this) {
        EvidenceClass.EVIDENCE -> R.string.e_evidence_class_evidence
        EvidenceClass.SEIZED_PROPERTY -> R.string.e_evidence_class_seized_property
        EvidenceClass.FOUND_PROPERTY -> R.string.e_evidence_class_found_property
        EvidenceClass.DAMAGED_PROPERTY -> R.string.e_evidence_class_damaged_property
        EvidenceClass.VEHICLE -> R.string.e_evidence_class_vehicle
        EvidenceClass.PERSON -> R.string.e_evidence_class_person
        EvidenceClass.WITNESS_STATEMENT -> R.string.e_evidence_class_witness_statement
        EvidenceClass.SCENE_CONTEXT -> R.string.e_evidence_class_scene_context
        EvidenceClass.OTHER -> R.string.e_evidence_class_other
    },
)

@Composable
fun ReportEvidenceStatus.texto(): String = stringResource(
    when (this) {
        ReportEvidenceStatus.COLLECTED -> R.string.e_report_evidence_status_collected
        ReportEvidenceStatus.LOGGED -> R.string.e_report_evidence_status_logged
        ReportEvidenceStatus.SUBMITTED -> R.string.e_report_evidence_status_submitted
    },
)

@Composable
fun StatusFilter.texto(): String = stringResource(
    when (this) {
        StatusFilter.ALL -> R.string.e_status_filter_all
        StatusFilter.DRAFT -> R.string.e_status_filter_draft
        StatusFilter.REVIEW -> R.string.e_status_filter_review
        StatusFilter.DONE -> R.string.e_status_filter_done
    },
)

@Composable
fun RmsStep.texto(): String = stringResource(
    when (this) {
        RmsStep.INFORMATION -> R.string.e_rms_step_information
        RmsStep.SUSPECTS -> R.string.e_rms_step_suspects
        RmsStep.SEIZED -> R.string.e_rms_step_seized
        RmsStep.MEDIA -> R.string.e_rms_step_media
    },
)
