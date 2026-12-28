(ns mathfacts.quiz
  "Pure game logic for the math facts quiz.

  Everything here is plain data in, plain data out, so it runs unchanged on
  the JVM (tests, and later server-side validation of logged attempts) and in
  the browser. No timers, no DOM.

  A round is a small state machine, driven by `:phase`:

    :idle -> :countdown -> :running <-> :correction
                              |
                              v
                          :finished  (-> :countdown again on restart)")

;; ---------------------------------------------------------------------------
;; Configuration

(def round-seconds 60)
(def countdown-ms 2000)
(def advance-ms 300)

(def operator-order [:add :sub :mul])

(def operators
  {:add {:label "+" :symbol "+" :f +
         :fixed-label "Fix second addend:"}
   :sub {:label "−" :symbol "−" :f -
         :fixed-label "Fix subtrahend:"}
   :mul {:label "x" :symbol "×" :f *
         :fixed-label "Fix second factor:"}})

(def initial-state
  {:settings {:op :add, :fixed nil}
   :phase :idle
   :time-left round-seconds
   :problem nil
   :input ""
   :feedback nil ; nil, :correct or :wrong
   :attempts []}) ; [{:problem {...} :given "12" :correct? true} ...]

(def ^:private fresh-round
  (dissoc initial-state :settings :phase))

;; ---------------------------------------------------------------------------
;; Problems

(defn candidates
  "Every problem the settings allow. Subtraction never goes negative, so the
  minuend runs from the subtrahend up to 9 (which also keeps a fixed
  subtrahend actually fixed)."
  [op fixed]
  (let [f (get-in operators [op :f])]
    (for [b (if fixed [fixed] (range 10))
          a (if (= op :sub) (range b 10) (range 10))]
      {:op op :a a :b b :answer (f a b)})))

(defn pick-problem
  "A random problem that differs from `previous`, unless the settings leave
  only one possible problem."
  [op fixed previous]
  (let [all (candidates op fixed)
        fresh (remove #{previous} all)]
    (rand-nth (vec (or (seq fresh) all)))))

(defn expression [{:keys [op a b]}]
  (str a " " (get-in operators [op :symbol]) " " b))

;; ---------------------------------------------------------------------------
;; Derived data

(defn score [attempts]
  (let [total (count attempts)
        correct (count (filter :correct? attempts))]
    {:correct correct
     :total total
     :accuracy (if (pos? total)
                 (Math/round (double (* 100 (/ correct total))))
                 0)}))

(defn locked?
  "Input is ignored outside a running round, and during the brief pause that
  shows the ✅ after a correct answer."
  [{:keys [phase feedback]}]
  (or (not= :running phase)
      (= :correct feedback)))

;; ---------------------------------------------------------------------------
;; Transitions: state -> state

(defn- next-problem [{:keys [settings problem] :as state}]
  (assoc state
         :problem (pick-problem (:op settings) (:fixed settings) problem)
         :input ""
         :feedback nil))

(defn start-countdown [state]
  (-> state
      (merge fresh-round)
      (assoc :phase :countdown)))

(defn begin-play [state]
  (if (= :countdown (:phase state))
    (-> state (assoc :phase :running) next-problem)
    state))

(defn tick [state]
  (if (= :running (:phase state))
    (let [time-left (dec (:time-left state))]
      (cond-> (assoc state :time-left time-left)
        (zero? time-left) (assoc :phase :finished)))
    state))

(defn- record-attempt [state input correct?]
  (update state :attempts conj {:problem (:problem state)
                                :given input
                                :correct? correct?}))

(defn press-digit [state digit]
  (if (locked? state)
    state
    (let [input (str (:input state) digit)
          expected (str (get-in state [:problem :answer]))]
      (cond
        (= input expected)
        (-> state
            (assoc :input input :feedback :correct)
            (record-attempt input true))

        (>= (count input) (count expected))
        (-> state
            (assoc :input input :feedback :wrong :phase :correction)
            (record-attempt input false))

        :else
        (assoc state :input input)))))

(defn backspace [state]
  (if (locked? state)
    state
    (update state :input #(apply str (butlast %)))))

(defn advance
  "Moves on from a correct answer. Ignored if the round was reset or ended
  while the pause was pending."
  [state]
  (if (and (= :running (:phase state))
           (= :correct (:feedback state)))
    (next-problem state)
    state))

(defn continue-round [state]
  (if (= :correction (:phase state))
    (-> state (assoc :phase :running) next-problem)
    state))

(defn press-button
  "The big button is Start / Reset / Continue depending on the phase."
  [state]
  (case (:phase state)
    :correction (continue-round state)
    :countdown state
    (start-countdown state)))

;; ---------------------------------------------------------------------------
;; Actions

(defn handle-action
  "Applies one action (a vector like [:digit-pressed \"7\"]) to the state.
  Select values arrive as the raw strings from the DOM."
  [state [action arg]]
  (case action
    :operation-selected (let [op (keyword arg)]
                          (cond-> state
                            (contains? operators op) (assoc-in [:settings :op] op)))
    :fixed-selected (assoc-in state [:settings :fixed] (parse-long arg))
    :digit-pressed (press-digit state arg)
    :backspace-pressed (backspace state)
    :button-pressed (press-button state)
    :tick (tick state)
    :begin-play (begin-play state)
    :advance (advance state)
    (throw (ex-info "Unknown action" {:action action}))))

;; ---------------------------------------------------------------------------
;; Effects, derived from transitions

(defn- entered? [pred old new] (and (not (pred old)) (pred new)))
(defn- left? [pred old new] (and (pred old) (not (pred new))))

(defn- running? [state] (= :running (:phase state)))
(defn- countdown? [state] (= :countdown (:phase state)))
(defn- correct? [state] (= :correct (:feedback state)))

(defn effects
  "Side effects implied by going from `old` to `new`, as data:

    [:ticker/start]            start the once-a-second :tick
    [:ticker/stop]
    [:after ms action]         dispatch `action` after `ms`

  The ticker runs exactly while a round is running, so it pauses during a
  correction and a fresh second starts when play resumes."
  [old new]
  (cond-> []
    (entered? running? old new) (conj [:ticker/start])
    (left? running? old new) (conj [:ticker/stop])
    (entered? countdown? old new) (conj [:after countdown-ms [:begin-play]])
    (entered? correct? old new) (conj [:after advance-ms [:advance]])))
