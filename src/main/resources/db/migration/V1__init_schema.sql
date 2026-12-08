CREATE TABLE user_accounts (
    id            BIGINT AUTO_INCREMENT PRIMARY KEY,
    full_name     VARCHAR(100) NOT NULL,
    email         VARCHAR(150) NOT NULL,
    password_hash VARCHAR(100) NOT NULL,
    phone         VARCHAR(20),
    role          VARCHAR(20)  NOT NULL,
    created_at    DATETIME(6)  NOT NULL,
    CONSTRAINT uk_user_email UNIQUE (email)
) ENGINE=InnoDB;

CREATE TABLE doctor_profiles (
    id             BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id        BIGINT       NOT NULL,
    specialization VARCHAR(100) NOT NULL,
    qualification  VARCHAR(150),
    room_number    VARCHAR(20),
    CONSTRAINT uk_doctor_user UNIQUE (user_id),
    CONSTRAINT fk_doctor_user FOREIGN KEY (user_id) REFERENCES user_accounts (id) ON DELETE CASCADE
) ENGINE=InnoDB;

CREATE TABLE clinic_sessions (
    id                      BIGINT AUTO_INCREMENT PRIMARY KEY,
    doctor_id               BIGINT      NOT NULL,
    session_date            DATE        NOT NULL,
    start_time              TIME        NOT NULL,
    end_time                TIME        NOT NULL,
    avg_minutes_per_patient INT         NOT NULL,
    max_tokens              INT         NOT NULL,
    status                  VARCHAR(15) NOT NULL,
    created_at              DATETIME(6) NOT NULL,
    CONSTRAINT fk_session_doctor FOREIGN KEY (doctor_id) REFERENCES doctor_profiles (id) ON DELETE CASCADE,
    INDEX idx_session_date (session_date)
) ENGINE=InnoDB;

CREATE TABLE appointment_tokens (
    id             BIGINT AUTO_INCREMENT PRIMARY KEY,
    session_id     BIGINT       NOT NULL,
    patient_id     BIGINT       NOT NULL,
    token_number   INT          NOT NULL,
    status         VARCHAR(20)  NOT NULL,
    symptoms       VARCHAR(255),
    booked_at      DATETIME(6)  NOT NULL,
    estimated_time DATETIME(6),
    called_at      DATETIME(6),
    completed_at   DATETIME(6),
    
    CONSTRAINT uk_session_token UNIQUE (session_id, token_number),
    CONSTRAINT fk_token_session FOREIGN KEY (session_id) REFERENCES clinic_sessions (id) ON DELETE CASCADE,
    CONSTRAINT fk_token_patient FOREIGN KEY (patient_id) REFERENCES user_accounts (id) ON DELETE CASCADE,
    INDEX idx_token_patient (patient_id)
) ENGINE=InnoDB;

CREATE TABLE prescriptions (
    id         BIGINT AUTO_INCREMENT PRIMARY KEY,
    token_id   BIGINT        NOT NULL,
    doctor_id  BIGINT        NOT NULL,
    patient_id BIGINT        NOT NULL,
    notes      VARCHAR(1000),
    created_at DATETIME(6)   NOT NULL,
    CONSTRAINT uk_prescription_token UNIQUE (token_id),
    CONSTRAINT fk_rx_token   FOREIGN KEY (token_id)   REFERENCES appointment_tokens (id) ON DELETE CASCADE,
    CONSTRAINT fk_rx_doctor  FOREIGN KEY (doctor_id)  REFERENCES doctor_profiles (id)    ON DELETE CASCADE,
    CONSTRAINT fk_rx_patient FOREIGN KEY (patient_id) REFERENCES user_accounts (id)      ON DELETE CASCADE,
    INDEX idx_rx_patient (patient_id)
) ENGINE=InnoDB;

CREATE TABLE prescribed_medicines (
    id                  BIGINT AUTO_INCREMENT PRIMARY KEY,
    prescription_id     BIGINT       NOT NULL,
    medicine_name       VARCHAR(150) NOT NULL,
    dosage_instructions VARCHAR(255),
    daily_doses         INT          NOT NULL,
    total_tablets_given INT          NOT NULL,
    start_date          DATE         NOT NULL,
    duration_days       INT          NOT NULL,
    course_end_date     DATE         NOT NULL,
    last_reminder_date  DATE,
    CONSTRAINT fk_med_rx FOREIGN KEY (prescription_id) REFERENCES prescriptions (id) ON DELETE CASCADE,
    INDEX idx_med_window (start_date, course_end_date)
) ENGINE=InnoDB;
