package org.aastrika.service.impl;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.aastrika.dto.response.LearnerPathDto;
import org.aastrika.entity.LearnerPath;
import org.aastrika.entity.LearnerPathKey;
import org.aastrika.entity.UserPassbook;
import org.aastrika.repository.LearnerPathRepository;
import org.aastrika.repository.UserPassbookRepository;
import org.aastrika.service.LearnerPathService;
import org.springframework.stereotype.Service;

import lombok.extern.slf4j.Slf4j;

/**
 * Port of sb-cb-ext's {@code LearnerPathService} + {@code UserPassbookService} (package
 * {@code org.sunbird.learnerPath.repository.service}), with these fixes over the source:
 * <ul>
 *   <li>POST validates the four key columns (400 instead of a Cassandra failure);</li>
 *   <li>{@code attemptcount} = the stored count + 1 (1 for a new row), not the request's value + 1;</li>
 *   <li>passbook items show their {@code effectivedate} as {@code lastCompletedTime}, not the read time;</li>
 *   <li>a passbook entry with a non-numeric {@code contextid} is skipped and logged, not a failed read;</li>
 *   <li>the merge puts learner-path rows first and drops passbook items a row already covers (the row
 *       wins even when it shows Fail).</li>
 * </ul>
 * Dates convert in UTC, the zone the sb-cb-ext pod ran in (this service runs in IST).
 *
 * <p>sb-cb-ext saved and returned its entity directly; here the API works in {@link LearnerPathDto}
 * and this class converts to and from the {@code LearnerPath} entity ({@code toEntity} / {@code toDto}).
 * Passbook entries are converted to the same DTO ({@code fromPassbook}) before the merge.
 */
@Slf4j
@Service
public class LearnerPathServiceImpl implements LearnerPathService {

    private final LearnerPathRepository learnerPathRepository;
    private final UserPassbookRepository userPassbookRepository;

    public LearnerPathServiceImpl(LearnerPathRepository learnerPathRepository,
                                  UserPassbookRepository userPassbookRepository) {
        this.learnerPathRepository = learnerPathRepository;
        this.userPassbookRepository = userPassbookRepository;
    }

    @Override
    public LearnerPathDto insertOrUpdate(LearnerPathDto learnerPath) {
        // new enrolment: set the enrolment datetime
        if (learnerPath.getDatetime() == null) {
            learnerPath.setDatetime(LearnerPathDto.nowUtc());
        }
        // last access time on every call
        learnerPath.setLastAccessTime(LearnerPathDto.nowUtc());
        // attempt count: the stored count + 1 (1 for a new row); the request's value is ignored
        learnerPath.setAttemptcount(getStoredAttemptCount(learnerPath));
        learnerPath.incrementAttemptCount();

        learnerPathRepository.save(toEntity(learnerPath));
        return learnerPath;
    }

    /** The stored row's attempt count; 0 for a new row or a stored null count. */
    private int getStoredAttemptCount(LearnerPathDto learnerPath) {
        LearnerPathKey key = new LearnerPathKey(learnerPath.getUserid(), learnerPath.getCourseid(),
                learnerPath.getBatchid(), learnerPath.getContentid());
        return learnerPathRepository.findById(key)
                .map(LearnerPath::getAttemptCount)
                .orElse(0);
    }

    @Override
    public List<LearnerPathDto> getLearnerPath(String userId, String courseId) {
        List<LearnerPathDto> learnerPaths;
        List<LearnerPathDto> userPassbooks;
        if (courseId != null) {
            userPassbooks = passbookItems(userId, courseId);
            learnerPaths = toDtos(learnerPathRepository.findByKeyUserIdAndKeyCourseId(userId, courseId));
        } else {
            userPassbooks = passbookItems(userId, null);
            learnerPaths = toDtos(learnerPathRepository.findByKeyUserId(userId));
        }
        return mergeLearnerPathFirst(learnerPaths, userPassbooks);
    }

    /**
     * Learner-path rows first, then the passbook items that no row already covers: an item is dropped
     * when a row has the same courseid + competencyid + competencylevel (the passbook's own duplicate key).
     * The row wins even when it shows Fail and the passbook entry shows the level passed.
     */
    private static List<LearnerPathDto> mergeLearnerPathFirst(List<LearnerPathDto> learnerPaths,
                                                              List<LearnerPathDto> userPassbooks) {
        Set<String> learnerPathKeys = new HashSet<>();
        for (LearnerPathDto learnerPath : learnerPaths) {
            learnerPathKeys.add(mergeKey(learnerPath));
        }
        List<LearnerPathDto> merged = new ArrayList<>(learnerPaths);
        for (LearnerPathDto passbookItem : userPassbooks) {
            if (!learnerPathKeys.contains(mergeKey(passbookItem))) {
                merged.add(passbookItem);
            }
        }
        return merged;
    }

    /** courseid + competencyid + competencylevel: a row and a passbook item with the same key are one record. */
    private static String mergeKey(LearnerPathDto item) {
        return item.getCourseid() + "|" + item.getCompetencyid() + "|" + item.getcompetencylevel();
    }

    /** The user's passbook entries (all types) as learner-path items; only one course's when courseId is given. */
    private List<LearnerPathDto> passbookItems(String userId, String courseId) {
        List<LearnerPathDto> items = new ArrayList<>();
        for (UserPassbook passbook : userPassbookRepository.findByKeyUserId(userId)) {
            Map<String, String> acquiredDetails = passbook.getAcquiredDetails();
            if (courseId != null && !(acquiredDetails != null && acquiredDetails.containsKey("courseId")
                    && acquiredDetails.get("courseId").equals(courseId))) {
                continue;
            }
            Integer competencyLevel = competencyLevel(passbook.getKey().getContextId());
            if (competencyLevel == null) {
                // one bad entry must not fail the whole read: skip it and keep the rest
                log.warn("Learner path: skipping passbook entry with non-numeric contextid '{}' "
                                + "(userId={}, typeName={}, acquiredChannel={}, typeId={})",
                        passbook.getKey().getContextId(), userId, passbook.getKey().getTypeName(),
                        passbook.getKey().getAcquiredChannel(), passbook.getKey().getTypeId());
                continue;
            }
            items.add(fromPassbook(passbook, competencyLevel));
        }
        return items;
    }

    /** The passbook contextid as a competency level, or null when it is not a whole number. */
    private static Integer competencyLevel(String contextId) {
        try {
            return Integer.parseInt(contextId);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static LearnerPathDto fromPassbook(UserPassbook passbook, int competencyLevel) {
        Map<String, String> acquiredDetails = passbook.getAcquiredDetails();
        LearnerPathDto learnerPath = new LearnerPathDto();
        learnerPath.setUserid(passbook.getKey().getUserId());
        learnerPath.setContentType(passbook.getKey().getAcquiredChannel());
        learnerPath.setCompetencyid(passbook.getKey().getTypeId());
        learnerPath.setcompetencylevel(competencyLevel);
        learnerPath.setCompletionpercentage(100);
        learnerPath.setPassFailStatus("Pass");
        // completed when the passbook entry was earned, not at read time
        learnerPath.restoreLastCompletedTime(toLocal(passbook.getKey().getEffectiveDate()));
        if (acquiredDetails != null) {
            learnerPath.setCourseid(acquiredDetails.get("courseId"));
            learnerPath.setContentid(acquiredDetails.getOrDefault("ResourseId", ""));
        }
        return learnerPath;
    }

    private static List<LearnerPathDto> toDtos(List<LearnerPath> rows) {
        List<LearnerPathDto> dtos = new ArrayList<>();
        for (LearnerPath row : rows) {
            dtos.add(toDto(row));
        }
        return dtos;
    }

    private static LearnerPathDto toDto(LearnerPath row) {
        LearnerPathKey key = row.getKey();
        return LearnerPathDto.stored(key.getUserId(), key.getCourseId(), key.getBatchId(), key.getContentId(),
                row.getCompetencyId(),
                row.getCompetencyLevel() == null ? 0 : row.getCompetencyLevel(),
                row.getCompletionPercentage() == null ? 0d : row.getCompletionPercentage(),
                toLocal(row.getDatetime()), toLocal(row.getLastAccessTime()), toLocal(row.getLastCompletedTime()),
                row.getContentType(), row.getPassFailStatus(),
                row.getAttemptCount() == null ? 0 : row.getAttemptCount());
    }

    private static LearnerPath toEntity(LearnerPathDto dto) {
        LearnerPath row = new LearnerPath();
        row.setKey(new LearnerPathKey(dto.getUserid(), dto.getCourseid(), dto.getBatchid(), dto.getContentid()));
        row.setCompetencyId(dto.getCompetencyid());
        row.setCompetencyLevel(dto.getcompetencylevel());
        row.setCompletionPercentage(dto.getCompletionpercentage());
        row.setDatetime(toInstant(dto.getDatetime()));
        row.setLastAccessTime(toInstant(dto.getLastAccessTime()));
        row.setLastCompletedTime(toInstant(dto.getLastCompletedTime()));
        row.setContentType(dto.getContentType());
        row.setPassFailStatus(dto.getPassFailStatus());
        row.setAttemptCount(dto.getAttemptcount());
        return row;
    }

    private static LocalDateTime toLocal(Instant instant) {
        return instant == null ? null : LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private static Instant toInstant(LocalDateTime dateTime) {
        return dateTime == null ? null : dateTime.toInstant(ZoneOffset.UTC);
    }
}
