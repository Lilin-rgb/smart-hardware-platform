package com.hardware.platform.dto;

import java.util.List;

public class QaVO {

    private String question;
    private boolean matched;
    private boolean hasData;
    private String intent;
    private String answer;
    private Object data;
    private List<String> supportedExamples;

    public QaVO() {
    }

    public static QaVO answered(String question, String intent, boolean hasData,
                                      String answer, Object data, List<String> examples) {
        QaVO res = new QaVO();
        res.setQuestion(question);
        res.setMatched(true);
        res.setHasData(hasData);
        res.setIntent(intent);
        res.setAnswer(answer);
        res.setData(data);
        res.setSupportedExamples(examples);
        return res;
    }

    public static QaVO unsupported(String question, String answer, List<String> examples) {
        QaVO res = new QaVO();
        res.setQuestion(question);
        res.setMatched(false);
        res.setHasData(false);
        res.setIntent("UNSUPPORTED");
        res.setAnswer(answer);
        res.setData(null);
        res.setSupportedExamples(examples);
        return res;
    }

    public String getQuestion() {
        return question;
    }

    public void setQuestion(String question) {
        this.question = question;
    }

    public boolean isMatched() {
        return matched;
    }

    public void setMatched(boolean matched) {
        this.matched = matched;
    }

    public boolean isHasData() {
        return hasData;
    }

    public void setHasData(boolean hasData) {
        this.hasData = hasData;
    }

    public String getIntent() {
        return intent;
    }

    public void setIntent(String intent) {
        this.intent = intent;
    }

    public String getAnswer() {
        return answer;
    }

    public void setAnswer(String answer) {
        this.answer = answer;
    }

    public Object getData() {
        return data;
    }

    public void setData(Object data) {
        this.data = data;
    }

    public List<String> getSupportedExamples() {
        return supportedExamples;
    }

    public void setSupportedExamples(List<String> supportedExamples) {
        this.supportedExamples = supportedExamples;
    }
}
