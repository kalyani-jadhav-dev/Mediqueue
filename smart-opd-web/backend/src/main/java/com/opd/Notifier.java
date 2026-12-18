package com.opd;

import com.opd.Models.Notification;
import com.opd.Models.Patient;
import org.springframework.stereotype.Service;

/** Saves an alert for a patient; the website shows it in the patient's Notifications page (with a bell badge). */
@Service
public class Notifier {
    private final Repos.Notifications repo;

    public Notifier(Repos.Notifications repo) { this.repo = repo; }

    public void notify(Patient p, String category, String body) {
        Notification n = new Notification();
        n.patientId = p.id;
        n.category = category;
        n.body = body;
        repo.save(n);
    }
}
