package org.aastrika.dto.response;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import jakarta.validation.constraints.NotBlank;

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
// TODO(lombok): replace the plain getters/setters with class-level @Getter/@Setter, keeping the JSON
//  contract (LearnerPathDtoTest pins it): keep the hand-written setCompletionpercentage /
//  setDatetime (side effects) and getcompetencylevel / setcompetencylevel (lowercase names); add
//  @Setter(AccessLevel.NONE) on lastCompletedTime; keep stored(), nowUtc(), incrementAttemptCount(),
//  restoreLastCompletedTime(); then update the "Hand-written, not Lombok" note above.
public class LearnerPathDto {

    // the table's primary key (userid + courseid, batchid, contentid): all four are required on POST
    @NotBlank(message = "is required")
    private String userid;
    @NotBlank(message = "is required")
    private String courseid;
    @NotBlank(message = "is required")
    private String batchid;
    @NotBlank(message = "is required")
    private String contentid;
    private String competencyid;
    private int competencylevel;
    private double completionpercentage;
    private LocalDateTime datetime;
    private LocalDateTime lastAccessTime;
    // output only, as in sb-cb-ext (no setter, snake_case field): a request body must not set it. Without
    // this, Jackson would write the body's value through the field, since its name matches getLastCompletedTime()
    @JsonProperty(access = JsonProperty.Access.READ_ONLY)
    private LocalDateTime lastCompletedTime;
    private String contentType;
    private String passFailStatus = "Fail";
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
        dto.lastAccessTime = lastAccessTime;
        dto.lastCompletedTime = lastCompletedTime;
        dto.contentType = contentType;
        dto.passFailStatus = passFailStatus;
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

    // Called by Jackson for the body's "completionpercentage" on POST /learnerpath, and directly by the assessment submit.
    // As sb-cb-ext: 100 also marks Pass and stamps lastCompletedTime; any other value leaves passFailStatus as it is.
    public void setCompletionpercentage(double completionpercentage) {
        this.completionpercentage = completionpercentage;
        if (completionpercentage == 100) {
            this.passFailStatus = "Pass";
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
        return lastAccessTime;
    }

    public void setLastAccessTime(LocalDateTime lastAccessTime) {
        this.lastAccessTime = lastAccessTime;
    }

    public LocalDateTime getLastCompletedTime() {
        return lastCompletedTime;
    }

    private void updateLastCompletedTime() {
        this.lastCompletedTime = nowUtc();
    }

    public String getContentType() {
        return contentType;
    }

    public void setContentType(String contentType) {
        this.contentType = contentType;
    }

    public String getPassFailStatus() {
        return passFailStatus;
    }

    public void setPassFailStatus(String passFailStatus) {
        this.passFailStatus = passFailStatus;
    }

    public int getAttemptcount() {
        return attemptcount;
    }

    public void incrementAttemptCount() {
        this.attemptcount++;
    }

    /**
     * Sets the completion time from stored data (a passbook item's effectivedate). Deliberately not
     * named set…, so Jackson cannot fill it from a request body (sb-cb-ext had no setter for it either).
     */
    public void restoreLastCompletedTime(LocalDateTime lastCompletedTime) {
        this.lastCompletedTime = lastCompletedTime;
    }

    public void setAttemptcount(int attemptcount) {
        this.attemptcount = attemptcount;
    }
}
