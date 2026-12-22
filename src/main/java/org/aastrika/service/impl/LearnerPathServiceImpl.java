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

/**
 * Port of sb-cb-ext's {@code LearnerPathService} + {@code UserPassbookService} (package
 * {@code org.sunbird.learnerPath.repository.service}). Behaviour is copied as-is on purpose, quirks
 * included, so the migrated API matches what runs today; fixes come later as separate changes:
 * <ul>
 *   <li>no request validation: a missing key column fails in Cassandra;</li>
 *   <li>{@code attemptcount} = the request's value + 1, not the stored count + 1;</li>
 *   <li>passbook items get {@code lastCompletedTime} = now on every read;</li>
 *   <li>a non-numeric passbook {@code contextid} fails the whole read ({@code Integer.parseInt});</li>
 *   <li>the merge goes through a HashSet without equals, so nothing is de-duplicated and order is random.</li>
 * </ul>
 * Dates convert in UTC, the zone the sb-cb-ext pod ran in (this service runs in IST).
 *
 * <p>sb-cb-ext saved and returned its entity directly; here the API works in {@link LearnerPathDto}
 * and this class converts to and from the {@code LearnerPath} entity ({@code toEntity} / {@code toDto}).
 * Passbook entries are converted to the same DTO ({@code fromPassbook}) before the merge.
 */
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
        // attempt count + 1 (on the request's value, as in sb-cb-ext)
        learnerPath.incrementAttemptCount();

        learnerPathRepository.save(toEntity(learnerPath));
        return learnerPath;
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
        // sb-cb-ext merge (HashSet without equals: no de-duplication, random order)
        Set<LearnerPathDto> mergedSet = new HashSet<>(learnerPaths);
        mergedSet.addAll(userPassbooks);
        return new ArrayList<>(mergedSet);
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
            items.add(fromPassbook(passbook));
        }
        return items;
    }

    private static LearnerPathDto fromPassbook(UserPassbook passbook) {
        Map<String, String> acquiredDetails = passbook.getAcquiredDetails();
        LearnerPathDto learnerPath = new LearnerPathDto();
        learnerPath.setUserid(passbook.getKey().getUserId());
        learnerPath.setContentType(passbook.getKey().getAcquiredChannel());
        learnerPath.setCompetencyid(passbook.getKey().getTypeId());
        learnerPath.setcompetencylevel(Integer.parseInt(passbook.getKey().getContextId()));
        learnerPath.setCompletionpercentage(100);
        learnerPath.setPassFailStatus("Pass");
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
