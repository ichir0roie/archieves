package io.github.ichir0roie.archieves.api

// お知らせ・意見箱の口

/** 意見と返信の最大の長さ。API の app/core/support.py の MAX_FEEDBACK_LENGTH と揃える */
const val MAX_FEEDBACK_LENGTH = 2000

/** 返信先のメールアドレスの最大の長さ。API の app/core/support.py の MAX_EMAIL_LENGTH と揃える */
const val MAX_FEEDBACK_EMAIL_LENGTH = 254

/** 直近のお知らせ(API が件数を絞る)。新しい順 */
suspend fun ArchievesApi.announcements(): List<AnnouncementRead> = get("announcements")

/** 本人が送った意見と、その返信。新しい順 */
suspend fun ArchievesApi.feedbacks(): List<FeedbackRead> = get("feedbacks")

/** @param email null なら、API がログインしているアカウントのメールアドレスを使う */
suspend fun ArchievesApi.sendFeedback(
    body: String,
    email: String?,
): FeedbackRead = post("feedbacks", FeedbackCreate(body, email))
