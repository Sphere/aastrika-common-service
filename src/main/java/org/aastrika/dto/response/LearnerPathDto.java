package org.aastrika.dto.response;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/**
 * Learner-path item: request body of {@code POST /learnerpath} and item of both responses. A verbatim
 * port of sb-cb-ext's {@code org.sunbird.learnerPath.repository.model.LearnerPath} so the JSON contract
 * stays the same: Jackson reads the names from these getters/setters ({@code userid}, the lowercase
 * {@code getcompetencylevel}, camelCase {@code contentType}/{@code passFailStatus}, ...), and
 * {@link JsonPropertyOrder} pins the order seen on stage. Hand-written, not Lombok, because the setters
 * carry sb-cb-ext's side effects: {@code setCompletionpercentage(100)} marks Pass and stamps
 * {@code lastCompletedTime}; {@code setDatetime} only sets once; there is no {@code lastCompletedTime} setter.
 *
 * <p>Rows read from Cassandra use {@link #stored} instead of the setters: sb-cb-ext filled its entity by
 * field access, so those side effects never ran on read. "Now" is {@link #nowUtc()}: the sb-cb-ext pod
 * ran in UTC with millisecond clock values.
 */
@JsonPropertyOrder({"userid", "courseid", "batchid", "contentid", "competencyid", "competencylevel",
        "completionpercentage", "datetime", "attemptcount", "contentType", "lastAccessTime",
        "lastCompletedTime", "passFailStatus"})
public class LearnerPathDto {

    private String userid;
    private String courseid;
    private String batchid;
    private String contentid;
    private String competencyid;
    private int competencylevel;
    private double completionpercentage;
    private LocalDateTime datetime;
    private LocalDateTime last_access_time;
    private LocalDateTime last_completed_time;
    private String content_type;
    private String pass_fail_status = "Fail";
    private int attemptcount = 0;

    /** Current time as the sb-cb-ext pod produced it: UTC wall clock, millisecond precision. */
    public static LocalDateTime nowUtc() {
        return LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MILLIS);
    }

    /** A stored row as-is: plain field copy, none of the setter side effects (like sb-cb-ext's read). */
    public static LearnerPathDto stored(String userid, String courseid, String batchid, String contentid,
                                        String competencyid, int competencylevel, double completionpercentage,
                                        LocalDateTime datetime, LocalDateTime lastAccessTime,
                                        LocalDateTime lastCompletedTime, String contentType,
                                        String passFailStatus, int attemptcount) {
        LearnerPathDto dto = new LearnerPathDto();
        dto.userid = userid;
        dto.courseid = courseid;
        dto.batchid = batchid;
        dto.contentid = contentid;
        dto.competencyid = competencyid;
        dto.competencylevel = competencylevel;
        dto.completionpercentage = completionpercentage;
        dto.datetime = datetime;
        dto.last_access_time = lastAccessTime;
        dto.last_completed_time = lastCompletedTime;
        dto.content_type = contentType;
        dto.pass_fail_status = passFailStatus;
        dto.attemptcount = attemptcount;
        return dto;
    }

    public String getUserid() {
        return userid;
    }

    public void setUserid(String userid) {
        this.userid = userid;
    }

    public String getCourseid() {
        return courseid;
    }

    public void setCourseid(String courseid) {
        this.courseid = courseid;
    }

    public String getBatchid() {
        return batchid;
    }

    public void setBatchid(String batchid) {
        this.batchid = batchid;
    }

    public String getContentid() {
        return contentid;
    }

    public void setContentid(String contentid) {
        this.contentid = contentid;
    }

    public String getCompetencyid() {
        return competencyid;
    }

    public void setCompetencyid(String competencyid) {
        this.competencyid = competencyid;
    }

    public int getcompetencylevel() {
        return competencylevel;
    }

    public void setcompetencylevel(int competencylevel) {
        this.competencylevel = competencylevel;
    }

    public double getCompletionpercentage() {
        return completionpercentage;
    }

    /** As sb-cb-ext: 100 also marks Pass and stamps lastCompletedTime. */
    public void setCompletionpercentage(double completionpercentage) {
        this.completionpercentage = completionpercentage;
        if (completionpercentage == 100) {
            this.pass_fail_status = "Pass";
            updateLastCompletedTime();
        }
    }

    public LocalDateTime getDatetime() {
        return datetime;
    }

    /** As sb-cb-ext: set only once (the enrolment time). */
    public void setDatetime(LocalDateTime datetime) {
        if (this.datetime == null) {
            this.datetime = datetime;
        }
    }

    public LocalDateTime getLastAccessTime() {
        return last_access_time;
    }

    public void setLastAccessTime(LocalDateTime lastAccessTime) {
        this.last_access_time = lastAccessTime;
    }

    public LocalDateTime getLastCompletedTime() {
        return last_completed_time;
    }

    private void updateLastCompletedTime() {
        this.last_completed_time = nowUtc();
    }

    public String getContentType() {
        return content_type;
    }

    public void setContentType(String contentType) {
        this.content_type = contentType;
    }

    public String getPassFailStatus() {
        return pass_fail_status;
    }

    public void setPassFailStatus(String passFailStatus) {
        this.pass_fail_status = passFailStatus;
    }

    public int getAttemptcount() {
        return attemptcount;
    }

    public void incrementAttemptCount() {
        this.attemptcount++;
    }

    public void setAttemptcount(int attemptcount) {
        this.attemptcount = attemptcount;
    }
}
