package com.delta.aeria_nexus_prototype.feature.draftreport

import com.delta.aeria_nexus_prototype.ui.textos.texto
import com.delta.aeria_nexus_prototype.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.delta.aeria_nexus_prototype.data.EstadoDelInforme
import com.delta.aeria_nexus_prototype.data.model.ConfidenceLevel
import com.delta.aeria_nexus_prototype.data.model.NarrativeSegment
import com.delta.aeria_nexus_prototype.data.model.ReportIncident
import com.delta.aeria_nexus_prototype.data.model.Suspect
import com.delta.aeria_nexus_prototype.ui.components.AppScaffold
import com.delta.aeria_nexus_prototype.ui.components.CardSurface
import com.delta.aeria_nexus_prototype.ui.components.SectionLabel
import com.delta.aeria_nexus_prototype.ui.components.SourceBadge
import com.delta.aeria_nexus_prototype.ui.components.confidenceColor
import com.delta.aeria_nexus_prototype.ui.theme.AzulPrimario
import com.delta.aeria_nexus_prototype.ui.theme.BordeSutil
import com.delta.aeria_nexus_prototype.ui.theme.RojoSuave
import com.delta.aeria_nexus_prototype.ui.theme.Superficie
import com.delta.aeria_nexus_prototype.ui.theme.TextoPrincipal
import com.delta.aeria_nexus_prototype.ui.theme.TextoSecundario
import com.delta.aeria_nexus_prototype.ui.theme.TextoTerciario
import com.delta.aeria_nexus_prototype.ui.theme.VerdeOk

/**
 * Borrador que la IA de AeriaOne redacta con la evidencia subida. Cada parrafo se resalta segun la
 * confianza de la IA y al tocarlo se muestra su evidencia enlazada.
 */
@Composable
fun DraftReportScreen(
    viewModel: DraftReportViewModel,
    onBack: () -> Unit,
    onApproved: (String) -> Unit,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val incident = uiState.incident

    // Al confirmarse la aprobacion se navega al formulario RMS.
    LaunchedEffect(uiState.approved) {
        if (uiState.approved && incident != null) {
            viewModel.onApprovalHandled()
            onApproved(incident.id)
        }
    }

    // Mientras se rehace, el borrador anterior no se puede editar ni aprobar.
    if (incident == null || uiState.isLoading) {
        InformeNoDisponible(
            mensaje = mensajeSinBorrador(uiState),
            estaCargando = uiState.isLoading,
            sePuedeGenerar = uiState.cobertura?.sePuedeGenerar == true,
            onBack = onBack,
            onRetry = viewModel::cargar,
            onGenerate = viewModel::generar,
        )
        return
    }
    if (uiState.confirmarActualizacion) {
        ConfirmarActualizacionDialog(
            onConfirm = viewModel::confirmarGenerar,
            onDismiss = viewModel::cancelarActualizacion,
        )
    }

    Column(Modifier.fillMaxSize()) {
        ReportHeader(
            incident = incident,
            isEditing = uiState.isEditing,
            onBack = onBack,
            onToggleEdit = viewModel::toggleEditing,
            onApprove = viewModel::approve,
        )
        ConfidenceLegend(incident.narrative)
        HorizontalDivider(color = BordeSutil)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            uiState.cobertura?.let { cobertura ->
                CoberturaDelBorrador(
                    cobertura = cobertura,
                    aviso = avisoSobreElBorrador(uiState),
                    onUpdate = viewModel::generar,
                )
            } ?: avisoSobreElBorrador(uiState)?.let { aviso ->
                Text(text = aviso, color = TextoSecundario, fontSize = 14.sp)
            }
            ReportInfoHeader(incident)

            Column {
                SectionLabel(stringResource(R.string.incident_narrative), Modifier.padding(bottom = 4.dp))
                Text(
                    text = stringResource(R.string.tap_a_paragraph_to_see_linked_evidence),
                    color = TextoTerciario,
                    fontSize = 11.sp,
                    modifier = Modifier.padding(bottom = 12.dp),
                )
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    incident.narrative.forEach { segmento ->
                        NarrativeParagraph(
                            segment = segmento,
                            text = uiState.editedTexts[segmento.id] ?: segmento.text,
                            isSelected = segmento.id == uiState.selectedSegmentId,
                            isEditing = uiState.isEditing,
                            onClick = { viewModel.toggleSegment(segmento.id) },
                            onTextChange = { viewModel.onSegmentTextChange(segmento.id, it) },
                        )
                    }
                }
            }

            if (incident.suspects.isNotEmpty()) {
                Column {
                    SectionLabel(stringResource(R.string.persons_involved), Modifier.padding(bottom = 8.dp))
                    incident.suspects.forEach { sospechoso -> SuspectCard(sospechoso) }
                }
            }
        }
    }


    // Hoja inferior con la evidencia del parrafo seleccionado.
    val seleccionado = incident.narrative.find { it.id == uiState.selectedSegmentId }
    if (seleccionado != null) {
        LinkedEvidenceSheet(segment = seleccionado, onDismiss = viewModel::clearSelection)
    }
}

/** Lo que se ve mientras no hay informe. Nunca se rellena con un texto de ejemplo. */
@Composable
private fun InformeNoDisponible(
    mensaje: String,
    estaCargando: Boolean,
    sePuedeGenerar: Boolean,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onGenerate: () -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        IconButton(onClick = onBack, modifier = Modifier.padding(8.dp)) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back), tint = TextoPrincipal)
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        ) {
            if (estaCargando) {
                CircularProgressIndicator(color = AzulPrimario)
            }
            Text(
                text = mensaje,
                color = TextoSecundario,
                fontSize = 14.sp,
                lineHeight = 20.sp,
                textAlign = TextAlign.Center,
            )
            if (!estaCargando) {
                Button(
                    onClick = if (sePuedeGenerar) onGenerate else onRetry,
                    modifier = Modifier.heightIn(min = 48.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = AzulPrimario),
                ) {
                    Text(if (sePuedeGenerar) stringResource(R.string.generate_draft) else stringResource(R.string.check_again_2))
                }
            }
        }
    }
}

@Composable
private fun mensajeSinBorrador(uiState: DraftReportUiState): String {
    val rechazo = uiState.respuesta?.let { mensajeDe(it) }
    val seHaParado = uiState.estado == EstadoDelInforme.ANALIZANDO && !uiState.isLoading
    return when {
        rechazo != null -> rechazo
        seHaParado -> stringResource(R.string.the_analysis_seems_to_have_stopped_you_c)
        else -> mensajeDe(uiState.estado)
    }
}

/** Por que no se pudo actualizar el borrador que se esta viendo, si es el caso. */
@Composable
private fun avisoSobreElBorrador(uiState: DraftReportUiState): String? {
    val noEsElNuevo = uiState.estado != EstadoDelInforme.LISTO
    return uiState.respuesta?.let { mensajeDe(it) }
        ?: if (noEsElNuevo) stringResource(R.string.this_is_the_previous_draft, mensajeDe(uiState.estado)) else null
}

@Composable
private fun mensajeDe(estado: EstadoDelInforme?): String = when (estado) {
    null, EstadoDelInforme.LISTO -> stringResource(R.string.requesting_the_report_from_aeriaone)
    EstadoDelInforme.ANALIZANDO ->
        stringResource(R.string.aeriaone_is_analyzing_the_evidence_this)
    EstadoDelInforme.SIN_EMPEZAR ->
        stringResource(R.string.the_analysis_has_not_started_yet_check_t)
    EstadoDelInforme.SIN_NARRATIVA ->
        stringResource(R.string.the_analysis_finished_but_it_found_nothi)
    EstadoDelInforme.ANALISIS_FALLIDO ->
        stringResource(R.string.aeriaone_could_not_analyze_this_incident)
    EstadoDelInforme.NO_SUBIDO ->
        stringResource(R.string.aeriaone_has_no_evidence_for_this_incide)
    EstadoDelInforme.SIN_SESION ->
        stringResource(R.string.no_aeriaone_session_with_access_to_this)
    EstadoDelInforme.ERROR ->
        stringResource(R.string.the_report_could_not_be_retrieved_from_a)
}

@Composable
private fun ReportHeader(
    incident: ReportIncident,
    isEditing: Boolean,
    onBack: () -> Unit,
    onToggleEdit: () -> Unit,
    onApprove: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Superficie)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back), tint = TextoPrincipal)
        }
        Column(Modifier.weight(1f)) {
            Text(
                text = incident.caseNumber,
                color = TextoTerciario,
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
            )
            Text(
                text = stringResource(R.string.ai_generated_report),
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        IconButton(onClick = onToggleEdit) {
            Icon(
                Icons.Filled.Edit,
                contentDescription = if (isEditing) stringResource(R.string.stop_editing) else stringResource(R.string.edit_report),
                tint = if (isEditing) AzulPrimario else TextoSecundario,
                modifier = Modifier.size(18.dp),
            )
        }
        Button(
            onClick = onApprove,
            colors = ButtonDefaults.buttonColors(containerColor = VerdeOk.copy(alpha = 0.9f)),
            shape = RoundedCornerShape(8.dp),
        ) {
            Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.approve), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun ConfidenceLegend(narrative: List<NarrativeSegment>) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Superficie.copy(alpha = 0.5f))
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            text = stringResource(R.string.ai_confidence),
            color = TextoTerciario,
            fontSize = 10.sp,
            letterSpacing = 1.5.sp,
        )
        ConfidenceLevel.entries.forEach { nivel ->
            val cantidad = narrative.count { it.confidence == nivel }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "$cantidad",
                    modifier = Modifier
                        .background(confidenceColor(nivel).copy(alpha = 0.15f), RoundedCornerShape(4.dp))
                        .padding(horizontal = 6.dp, vertical = 1.dp),
                    color = confidenceColor(nivel),
                    fontSize = 10.sp,
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = when (nivel) {
                        ConfidenceLevel.HIGH -> stringResource(R.string.high)
                        ConfidenceLevel.MEDIUM -> stringResource(R.string.med)
                        ConfidenceLevel.LOW -> stringResource(R.string.low)
                    },
                    color = confidenceColor(nivel),
                    fontSize = 12.sp,
                )
            }
        }
    }
}

@Composable
private fun ReportInfoHeader(incident: ReportIncident) {
    CardSurface {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Filled.Shield,
                    contentDescription = null,
                    tint = AzulPrimario,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.police_report_ai_draft),
                    color = AzulPrimario,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 2.sp,
                )
            }
            LabeledValue(stringResource(R.string.case_number), incident.caseNumber, mono = true)
            LabeledValue(stringResource(R.string.incident_type), incident.type)
            LabeledValue(stringResource(R.string.date_time), "${incident.date} · ${incident.startTime}")
            LabeledValue(stringResource(R.string.reporting_officer), "${incident.officer.name} · ${incident.officer.badge}")
            LabeledValue(stringResource(R.string.location), incident.location)
        }
    }
}

@Composable
private fun LabeledValue(label: String, value: String, mono: Boolean = false) {
    Column {
        Text(
            text = label.uppercase(),
            color = TextoTerciario,
            fontSize = 10.sp,
            letterSpacing = 1.sp,
        )
        Text(
            text = value,
            color = TextoPrincipal,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            fontFamily = if (mono) FontFamily.Monospace else FontFamily.Default,
        )
    }
}

@Composable
private fun NarrativeParagraph(
    segment: NarrativeSegment,
    text: String,
    isSelected: Boolean,
    isEditing: Boolean,
    onClick: () -> Unit,
    onTextChange: (String) -> Unit,
) {
    val color = confidenceColor(segment.confidence)

    if (isEditing) {
        OutlinedTextField(
            value = text,
            onValueChange = onTextChange,
            modifier = Modifier.fillMaxWidth(),
            textStyle = androidx.compose.ui.text.TextStyle(
                color = TextoPrincipal,
                fontSize = 14.sp,
                lineHeight = 22.sp,
            ),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = color.copy(alpha = 0.08f),
                unfocusedContainerColor = color.copy(alpha = 0.08f),
                focusedBorderColor = color.copy(alpha = 0.4f),
                unfocusedBorderColor = color.copy(alpha = 0.2f),
            ),
        )
    } else {
        val borde = if (isSelected) color.copy(alpha = 0.6f) else Color.Transparent
        Text(
            text = text,
            modifier = Modifier
                .fillMaxWidth()
                .background(color.copy(alpha = 0.08f), RoundedCornerShape(6.dp))
                .border(1.dp, borde, RoundedCornerShape(6.dp))
                .clickable(onClick = onClick)
                .padding(10.dp),
            color = TextoPrincipal,
            fontSize = 14.sp,
            lineHeight = 22.sp,
        )
    }
}

@Composable
private fun SuspectCard(suspect: Suspect) {
    CardSurface {
        Column(Modifier.padding(16.dp)) {
            Text(
                text = suspect.name,
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = stringResource(R.string.dob, suspect.dob, suspect.gender, suspect.height, suspect.weight),
                modifier = Modifier.padding(vertical = 6.dp),
                color = TextoSecundario,
                fontSize = 12.sp,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                suspect.charges.forEach { cargo ->
                    Text(
                        text = cargo,
                        modifier = Modifier
                            .background(RojoSuave.copy(alpha = 0.1f), RoundedCornerShape(4.dp))
                            .border(1.dp, RojoSuave.copy(alpha = 0.2f), RoundedCornerShape(4.dp))
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                        color = RojoSuave,
                        fontSize = 10.sp,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LinkedEvidenceSheet(segment: NarrativeSegment, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Superficie) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            SectionLabel(stringResource(R.string.linked_evidence))
            Spacer(Modifier.height(12.dp))

            // Nivel de confianza del parrafo, con icono ademas de color.
            val color = confidenceColor(segment.confidence)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(color.copy(alpha = 0.1f), RoundedCornerShape(8.dp))
                    .border(1.dp, color.copy(alpha = 0.2f), RoundedCornerShape(8.dp))
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = if (segment.confidence == ConfidenceLevel.HIGH) Icons.Filled.Check else Icons.Filled.Warning,
                    contentDescription = null,
                    tint = color,
                    modifier = Modifier.size(14.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = segment.confidence.texto(),
                    color = color,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
            Spacer(Modifier.height(12.dp))

            val referencia = segment.evidenceRef
            if (referencia != null) {
                CardSurface {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SourceBadge(referencia.source)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = referencia.clipStart,
                                color = TextoPrincipal,
                                fontSize = 12.sp,
                                fontFamily = FontFamily.Monospace,
                            )
                            Icon(
                                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = stringResource(R.string.to),
                                tint = TextoSecundario,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = referencia.clipEnd,
                                color = TextoPrincipal,
                                fontSize = 12.sp,
                                fontFamily = FontFamily.Monospace,
                            )
                        }
                        HorizontalDivider(color = BordeSutil)
                        Text(
                            text = stringResource(R.string.linked_transcript),
                            color = TextoTerciario,
                            fontSize = 10.sp,
                            letterSpacing = 1.sp,
                        )
                        Text(
                            text = "\"${referencia.transcriptSnippet}\"",
                            color = TextoPrincipal,
                            fontSize = 12.sp,
                            fontStyle = FontStyle.Italic,
                            lineHeight = 18.sp,
                        )
                    }
                }
            } else {
                Text(
                    text = stringResource(R.string.no_linked_evidence_manual_review_recomme),
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(RojoSuave.copy(alpha = 0.05f), RoundedCornerShape(8.dp))
                        .border(1.dp, RojoSuave.copy(alpha = 0.2f), RoundedCornerShape(8.dp))
                        .padding(12.dp),
                    color = RojoSuave,
                    fontSize = 12.sp,
                )
            }
        }
    }
}
