(ns mathfacts.ui
  "Views: plain functions from state to hiccup. Event handlers are data (a
  vector of actions), interpreted by the dispatcher in mathfacts.core."
  (:require [mathfacts.quiz :as quiz]))

;; ---------------------------------------------------------------------------
;; Derived display values

(defn- problem-text [{:keys [phase problem input attempts]}]
  (case phase
    (:running :correction)
    (str (quiz/expression problem) " = " (if (seq input) input "?"))

    :finished
    (let [{:keys [correct total accuracy]} (quiz/score attempts)]
      (str "You got " correct "/" total " correct (" accuracy "%)"))

    ""))

(defn- feedback-icon [{:keys [phase feedback]}]
  (when (#{:running :correction} phase)
    (case feedback
      :correct "✅"
      :wrong "❌"
      nil)))

(defn- correction-text [{:keys [phase problem]}]
  (when (= :correction phase)
    (str (quiz/expression problem) " = " (:answer problem))))

(defn- button-label [{:keys [phase]}]
  (case phase
    :countdown "Get ready..."
    :running "Reset"
    :correction "Continue"
    "Start"))

;; ---------------------------------------------------------------------------
;; Components

(defn- setup-view [{:keys [op fixed]}]
  [:div#setup
   [:label {:for "operation"} "Operation:"]
   [:select#operation {:on {:change [[:operation-selected :event.target/value]]}}
    (for [k quiz/operator-order]
      [:option {:value (name k)
                :selected (= k op)}
       (get-in quiz/operators [k :label])])]
   [:label {:for "fixedValue"} (get-in quiz/operators [op :fixed-label])]
   [:select#fixedValue {:on {:change [[:fixed-selected :event.target/value]]}}
    [:option {:value "" :selected (nil? fixed)} "Random"]
    (for [n (range 10)]
      [:option {:value (str n)
                :selected (= n fixed)}
       (str n)])]])

(def ^:private keypad-layout
  ["7" "8" "9" "4" "5" "6" "1" "2" "3" "0" :backspace])

(defn- keypad-view []
  [:div#keypad
   (for [k keypad-layout]
     (cond
       (= :backspace k)
       [:button#backspace.key {:aria-label "Backspace"
                               :on {:click [[:backspace-pressed]]}}
        "⌫"]

       (= "0" k)
       [:button#key-0.key {:on {:click [[:digit-pressed k]]}} k]

       :else
       [:button.key {:on {:click [[:digit-pressed k]]}} k]))])

(defn- game-view [{:keys [phase time-left] :as state}]
  [:div#game-container
   [:div#timer (str "Time: " time-left)]
   [:div#problem-row
    [:div#problem (problem-text state)]
    [:div#feedback {:aria-live "polite"} (feedback-icon state)]]
   [:div#correction {:aria-live "polite"} (correction-text state)]
   [:button#reset {:class (when (= :countdown phase) ["pulsing"])
                   :disabled (= :countdown phase)
                   :on {:click [[:button-pressed]]}}
    (button-label state)]
   (keypad-view)])

(defn view [state]
  [:div
   [:h1 "Math Facts Practice"]
   (setup-view (:settings state))
   (game-view state)])
