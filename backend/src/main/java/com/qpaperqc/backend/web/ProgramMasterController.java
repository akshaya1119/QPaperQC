package com.qpaperqc.backend.web;

import com.qpaperqc.backend.application.ProgramMasterService;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ExamTypeMaster;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.GroupMaster;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ProgramMaster;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.SessionMaster;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.ExamTypeMasterRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.GroupMasterRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.SessionMasterRepository;
import com.qpaperqc.backend.web.dto.ProgramMasterRequest;
import com.qpaperqc.backend.web.dto.ProgramMasterResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/v1/tenant/programs")
public class ProgramMasterController {

    private final ProgramMasterService programMasterService;
    private final GroupMasterRepository groupMasterRepository;
    private final SessionMasterRepository sessionMasterRepository;
    private final ExamTypeMasterRepository examTypeMasterRepository;

    public ProgramMasterController(ProgramMasterService programMasterService, GroupMasterRepository groupMasterRepository,
                                    SessionMasterRepository sessionMasterRepository,
                                    ExamTypeMasterRepository examTypeMasterRepository) {
        this.programMasterService = programMasterService;
        this.groupMasterRepository = groupMasterRepository;
        this.sessionMasterRepository = sessionMasterRepository;
        this.examTypeMasterRepository = examTypeMasterRepository;
    }

    @GetMapping
    public List<ProgramMasterResponse> list() {
        Map<UUID, String> groupNames = groupMasterRepository.findAll().stream()
                .collect(Collectors.toMap(GroupMaster::getGroupId, GroupMaster::getGroupName));
        Map<UUID, String> sessionNames = sessionMasterRepository.findAll().stream()
                .collect(Collectors.toMap(SessionMaster::getSessionId, SessionMaster::getSessionName));
        Map<UUID, String> examTypeNames = examTypeMasterRepository.findAll().stream()
                .collect(Collectors.toMap(ExamTypeMaster::getExamTypeId, ExamTypeMaster::getExamTypeName));

        return programMasterService.list().stream()
                .map(program -> toResponse(program, groupNames, sessionNames, examTypeNames))
                .toList();
    }

    @PostMapping
    @PreAuthorize("hasRole('ADMINISTRATOR')")
    public ResponseEntity<ProgramMasterResponse> create(@Valid @RequestBody ProgramMasterRequest request,
                                                          Authentication authentication) {
        ProgramMaster created = programMasterService.create(
                request.programCode(), request.programName(), request.groupId(), request.sessionId(),
                request.examTypeId(), authentication.getName());
        return ResponseEntity.status(HttpStatus.CREATED).body(toResponse(created));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ADMINISTRATOR')")
    public ResponseEntity<ProgramMasterResponse> update(@PathVariable UUID id, @Valid @RequestBody ProgramMasterRequest request,
                                                          Authentication authentication) {
        ProgramMaster updated = programMasterService.update(
                id, request.programCode(), request.programName(), request.groupId(), request.sessionId(),
                request.examTypeId(), authentication.getName());
        return ResponseEntity.ok(toResponse(updated));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> handleBadRequest(IllegalArgumentException ex) {
        return ResponseEntity.badRequest().body(Map.of("error", ex.getMessage()));
    }

    @ExceptionHandler(NoSuchElementException.class)
    public ResponseEntity<Void> handleNotFound() {
        return ResponseEntity.notFound().build();
    }

    private ProgramMasterResponse toResponse(ProgramMaster program) {
        String groupName = groupMasterRepository.findById(program.getGroupId()).map(GroupMaster::getGroupName).orElse(null);
        String sessionName = sessionMasterRepository.findById(program.getSessionId()).map(SessionMaster::getSessionName).orElse(null);
        String examTypeName = examTypeMasterRepository.findById(program.getExamTypeId()).map(ExamTypeMaster::getExamTypeName).orElse(null);
        return new ProgramMasterResponse(
                program.getProgramId(), program.getProgramCode(), program.getProgramName(),
                program.getGroupId(), groupName, program.getSessionId(), sessionName,
                program.getExamTypeId(), examTypeName, program.getCreatedAt(), program.getUpdatedAt());
    }

    private ProgramMasterResponse toResponse(ProgramMaster program, Map<UUID, String> groupNames,
                                              Map<UUID, String> sessionNames, Map<UUID, String> examTypeNames) {
        return new ProgramMasterResponse(
                program.getProgramId(), program.getProgramCode(), program.getProgramName(),
                program.getGroupId(), groupNames.get(program.getGroupId()),
                program.getSessionId(), sessionNames.get(program.getSessionId()),
                program.getExamTypeId(), examTypeNames.get(program.getExamTypeId()),
                program.getCreatedAt(), program.getUpdatedAt());
    }
}
