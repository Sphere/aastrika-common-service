package org.aastrika.service.impl;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.aastrika.client.ContentClient;
import org.aastrika.config.CompetencyPassbookAsyncConfig;
import org.aastrika.dto.request.AcquiredDetail;
import org.aastrika.dto.request.AssessmentSubmitRequest;
import org.aastrika.dto.request.CompetencyDetail;
import org.aastrika.dto.request.PassbookUpdateRequest;
import org.aastrika.exception.ApiException;
import org.aastrika.service.AssessmentInfoService;
import org.aastrika.service.CompetencyPassbookService;
import org.aastrika.service.PassbookService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import lombok.extern.slf4j.Slf4j;

/**
 * Competency-level passbook update for assessment submit.
 *
 * <p>Two flows, chosen by the course's {@code competency} flag:
 * <ul>
 *   <li>Self-assessment ({@code competency: true}): each top-level child of the course is one level
 *       assessment and the child's {@code index} is the level; one {@code selfAssessment} entry for
 *       {@code competencies_v1[0]}.</li>
 *   <li>Course (anything else): one {@code course} entry for every competency + {@code level} listed in
 *       {@code competencies_v1}, one {@link PassbookService#updatePassbook} call each.</li>
 * </ul>
 *
 * <p>Flow: passed? → courseId? → course hierarchy → self-assessment or course flow →
 * {@link PassbookService#updatePassbook}. Runs asynchronously after submit; every outcome is logged as
 * a status and nothing is thrown back to the submit.
 */
@Service
@Slf4j
public class CompetencyPassbookServiceImpl implements CompetencyPassbookService {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final String TYPE_NAME = "competency";
    private static final String SELF_ASSESSMENT_CHANNEL = "selfAssessment";
    private static final String COURSE_CHANNEL = "course";
    private static final String ALREADY_EXISTS_MESSAGE = "Passbook entry already exist";

    // Response statuses
    static final String ADDED = "ADDED";
    static final String ALREADY_EXISTS = "ALREADY_EXISTS";
    static final String NOT_PASSED = "NOT_PASSED";
    static final String NOT_APPLICABLE = "NOT_APPLICABLE";
    static final String FAILED = "FAILED";

    private final ContentClient contentClient;
    private final PassbookService passbookService;
    private final AssessmentInfoService assessmentInfoService;
    private final double defaultPassPercentage;

    public CompetencyPassbookServiceImpl(ContentClient contentClient, PassbookService passbookService,
                                         AssessmentInfoService assessmentInfoService,
                                         @Value("${assessment.default-pass-percentage:60}") double defaultPassPercentage) {
        this.contentClient = contentClient;
        this.passbookService = passbookService;
        this.assessmentInfoService = assessmentInfoService;
        this.defaultPassPercentage = defaultPassPercentage;
    }

    @Override
    @Async(CompetencyPassbookAsyncConfig.EXECUTOR)
    public void recordCompetencyPassbook(String userId, AssessmentSubmitRequest assessmentSubmitRequest, Map<String, Object> score) {
        Map<String, Object> outcome = processCompetencyPassbook(userId, assessmentSubmitRequest, score);
        log.info("Competency passbook outcome: userId={}, contentId={}, courseId={}: {}",
                userId, assessmentSubmitRequest.getIdentifier(), assessmentSubmitRequest.getCourseId(), outcome);
    }

    private Map<String, Object> processCompetencyPassbook(String userId, AssessmentSubmitRequest assessmentSubmitRequest, Map<String, Object> score) {
        try {
            Object scoreValue = score.get("result");
            double scorePercent = scoreValue instanceof Number number ? number.doubleValue() : 0d;
            double passPercentage = assessmentSubmitRequest.getPassPercentage() == null ? defaultPassPercentage
                    : assessmentSubmitRequest.getPassPercentage();

            if (scorePercent < passPercentage) {
                return status(NOT_PASSED, "Score " + scorePercent + " is below pass percentage " + passPercentage);
            }

            String courseId = assessmentSubmitRequest.getCourseId();
            String contentId = assessmentSubmitRequest.getIdentifier();
            if (courseId == null || courseId.isBlank()) {
                return status(NOT_APPLICABLE, "courseId not provided in the request");
            }

            Map<String, Object> hierarchyContent = contentClient.getHierarchyContent(courseId);

            if (hierarchyContent == null) {
                return failed(userId, contentId, "Course hierarchy not found for " + courseId);
            }

            if (hierarchyContent.containsKey("competency") && Boolean.TRUE.equals(hierarchyContent.get("competency"))) {
                return processSelfAssessmentLevel(userId, assessmentSubmitRequest, hierarchyContent, courseId);
            } else {
                return processCourseLevels(userId, hierarchyContent, courseId);
            }

            // attempt row in user_assessment_info, moved from the UI proxy (never throws); commented out for testing
            // assessmentInfoService.save(userId, request, score);

        } catch (RuntimeException e) {
            return failed(userId, assessmentSubmitRequest.getIdentifier(), "Passbook update failed: " + e.getMessage());
        }
    }

    /** Self-assessment course: one selfAssessment row, level = index of the assessment among top-level children. */
    private Map<String, Object> processSelfAssessmentLevel(String userId, AssessmentSubmitRequest assessmentSubmitRequest,
                                                           Map<String, Object> hierarchyContent, String courseId) {
        String contentId = assessmentSubmitRequest.getIdentifier();
        // 4) level = index of the assessment among the course's top-level children
        Integer competencyLevel = findSelfAssessmentLevel(hierarchyContent, contentId);
        if (competencyLevel == null) {
            return failed(userId, contentId,
                    "Assessment " + contentId + " is not a top-level child of course " + courseId);
        }

        // 5) competency = first entry of competencies_v1
        List<Map<String, Object>> competenciesV1List = parseCompetenciesV1(hierarchyContent.get("competencies_v1"));
        Map<String, Object> competencyV1 = competenciesV1List.isEmpty() ? null : competenciesV1List.get(0);
        if (competencyV1 == null || competencyV1.get("competencyId") == null) {
            return failed(userId, contentId, "competencies_v1 missing on course " + courseId);
        }
        String competencyId = String.valueOf(competencyV1.get("competencyId"));
        String competencyName = toText(competencyV1.get("competencyName"));

        // 6) add the passbook entry (existing passbook rules apply: typeName, duplicates, createdBy)
        Map<String, Object> acquiredDetailsParams = new LinkedHashMap<>();
        acquiredDetailsParams.put("competencyName", competencyName);
        acquiredDetailsParams.put("courseId", courseId);
        acquiredDetailsParams.put("ResourseId", contentId); // key spelled as in existing passbook rows
        return addPassbookEntry(userId, SELF_ASSESSMENT_CHANNEL, competencyId, competencyName,
                String.valueOf(competencyLevel), acquiredDetailsParams);
    }

    /** Normal course: one "course" row for every competency + level listed in competencies_v1. */
    private Map<String, Object> processCourseLevels(String userId, Map<String, Object> hierarchyContent, String courseId) {
        List<Map<String, Object>> competenciesV1List = parseCompetenciesV1(hierarchyContent.get("competencies_v1"));
        if (competenciesV1List.isEmpty()) {
            return failed(userId, courseId, "competencies_v1 missing on course " + courseId);
        }
        String courseName = toText(hierarchyContent.get("name"));
        List<Map<String, Object>> levels = new ArrayList<>();
        for (Map<String, Object> competencyV1 : competenciesV1List) {
            Object competencyId = competencyV1.get("competencyId");
            Object competencyLevel = competencyV1.get("level");
            if (competencyId == null || competencyLevel == null) {
                levels.add(status(FAILED, "competencyId or level missing in competencies_v1 entry " + competencyV1));
                continue;
            }
            Map<String, Object> acquiredDetailsParams = new LinkedHashMap<>();
            acquiredDetailsParams.put("courseId", courseId);
            acquiredDetailsParams.put("courseName", courseName);
            levels.add(addPassbookEntry(userId, COURSE_CHANNEL, String.valueOf(competencyId),
                    toText(competencyV1.get("competencyName")), String.valueOf(competencyLevel), acquiredDetailsParams));
        }
        Map<String, Object> courseLevelsResult = status(overall(levels), levels.size() + " competency level(s) processed");
        courseLevelsResult.put("levels", levels);
        return courseLevelsResult;
    }

    /** ADDED if any level was added, ALREADY_EXISTS if every level already existed, otherwise FAILED. */
    private static String overall(List<Map<String, Object>> levels) {
        if (levels.stream().anyMatch(l -> ADDED.equals(l.get("status")))) {
            return ADDED;
        }
        return levels.stream().allMatch(l -> ALREADY_EXISTS.equals(l.get("status"))) ? ALREADY_EXISTS : FAILED;
    }

    /** Adds one passbook row; a duplicate comes back as ALREADY_EXISTS, any other rejection as FAILED. */
    private Map<String, Object> addPassbookEntry(String userId, String acquiredChannel, String competencyId,
                                                 String competencyName, String competencyLevel, Map<String, Object> acquiredDetailsParams) {
        try {
            passbookService.updatePassbook(userId,
                    buildRequest(userId, acquiredChannel, competencyId, competencyName, competencyLevel, acquiredDetailsParams));
        } catch (ApiException e) {
            // 7) duplicate: same competency + level + course already recorded
            if (ALREADY_EXISTS_MESSAGE.equals(e.getMessage())) {
                return addCompetencyLevel(status(ALREADY_EXISTS, ALREADY_EXISTS_MESSAGE), competencyId, competencyLevel);
            }
            log.warn("Passbook level not added: userId={}, channel={}, competencyId={}, level={}: {}",
                    userId, acquiredChannel, competencyId, competencyLevel, e.getMessage());
            return addCompetencyLevel(status(FAILED, "Passbook update failed: " + e.getMessage()), competencyId, competencyLevel);
        }
        log.info("Passbook level added: userId={}, channel={}, competencyId={}, level={}",
                userId, acquiredChannel, competencyId, competencyLevel);
        return addCompetencyLevel(status(ADDED, "Passbook entry added"), competencyId, competencyLevel);
    }

    /** Index of {@code contentId} among the course's top-level children, or null if not found. */
    @SuppressWarnings("unchecked")
    private static Integer findSelfAssessmentLevel(Map<String, Object> hierarchyContent, String contentId) {
        // Data: hierarchyContent is result -> content of the hierarchy response
        //  (GET /content/v3/hierarchy/{courseId}?hierarchyType=detail, via ContentClient.getHierarchyContent).
        //  For a self-assessment (competency: true) course, result -> content -> children holds the level
        //  assessments: each child's identifier is the assessment id (the request's identifier) and its
        //  index is the competency level, e.g.
        //  "result": { "content": { "competency": true, "children": [
        //      { "identifier": "do_...", "index": 1, ... },   <- level 1 assessment
        //      { "identifier": "do_...", "index": 2, ... } ] } }
        // TODO: only result -> content -> children (top level) is searched. Confirm with the content
        //  whether a level assessment can sit deeper (e.g. inside a unit: children -> children); if so,
        //  switch to a recursive search of children.
        Object competencyChildren = hierarchyContent.get("children");
        if (!(competencyChildren instanceof List<?> competencyChildrenList)) {
            return null;
        }
        for (Object competencyChild : competencyChildrenList) {
            if (!(competencyChild instanceof Map<?, ?> rawChild)) {
                continue;
            }
            Map<String, Object> competencyChildMap = (Map<String, Object>) rawChild;
            if (contentId.equals(competencyChildMap.get("identifier"))
                    && competencyChildMap.get("index") instanceof Number index) {
                return index.intValue();
            }
        }
        return null;
    }

    /**
     * All entries of {@code competencies_v1}. The hierarchy returns it either as a stringified JSON array
     * or as a JSON array (already deserialized into a List); both become a list of entry maps.
     */
    private static List<Map<String, Object>> parseCompetenciesV1(Object competenciesV1) {
        TypeReference<List<Map<String, Object>>> listOfEntries = new TypeReference<>() { };
        try {
            if (competenciesV1 instanceof String json) {
                return json.isBlank() ? List.of() : MAPPER.readValue(json, listOfEntries);
            }
            if (competenciesV1 instanceof List<?> array) {
                return MAPPER.convertValue(array, listOfEntries);
            }
            if (competenciesV1 != null) {
                log.warn("Unexpected competencies_v1 type {}: {}", competenciesV1.getClass().getSimpleName(), competenciesV1);
            }
            return List.of();
        } catch (Exception e) {
            log.warn("Unparseable competencies_v1: {}", competenciesV1);
            return List.of();
        }
    }

    private static PassbookUpdateRequest buildRequest(String userId, String acquiredChannel, String competencyId,
                                                      String competencyName, String level,
                                                      Map<String, Object> acquiredDetailsParams) {
        AcquiredDetail acquired = new AcquiredDetail();
        acquired.setAcquiredChannel(acquiredChannel);
        acquired.setCompetencyLevelId(level);
        acquired.setAdditionalParams(acquiredDetailsParams); // effectiveDate left null → passbook defaults to now

        CompetencyDetail detail = new CompetencyDetail();
        detail.setCompetencyId(competencyId);
        detail.setAdditionalParams(Map.of("competencyName", competencyName));
        detail.setAcquiredDetails(acquired);

        return new PassbookUpdateRequest(
                new PassbookUpdateRequest.Payload(userId, TYPE_NAME, List.of(detail)));
    }

    private static String toText(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private static Map<String, Object> status(String status, String message) {
        Map<String, Object> statusResult = new LinkedHashMap<>();
        statusResult.put("status", status);
        statusResult.put("message", message);
        return statusResult;
    }

    private static Map<String, Object> addCompetencyLevel(Map<String, Object> competencyLevelResult, String competencyId, String competencyLevel) {
        competencyLevelResult.put("competencyId", competencyId);
        competencyLevelResult.put("competencyLevelId", competencyLevel);
        return competencyLevelResult;
    }

    private static Map<String, Object> failed(String userId, String contentId, String message) {
        log.warn("Competency passbook not updated: userId={}, contentId={}: {}", userId, contentId, message);
        return status(FAILED, message);
    }
}
