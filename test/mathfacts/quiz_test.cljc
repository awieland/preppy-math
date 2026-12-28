(ns mathfacts.quiz-test
  (:require [clojure.test :refer [deftest is testing]]
            [mathfacts.quiz :as quiz]))

(defn- apply-actions [state & actions]
  (reduce quiz/handle-action state actions))

(def running
  (assoc quiz/initial-state
         :phase :running
         :problem {:op :add :a 5 :b 7 :answer 12}))

(deftest candidates-test
  (testing "fixed subtrahend stays fixed and never goes negative"
    (let [ps (quiz/candidates :sub 7)]
      (is (= #{7} (set (map :b ps))))
      (is (every? #(>= (:answer %) 0) ps))
      (is (= 3 (count ps)))))
  (testing "multiplication by a fixed factor covers 0-9"
    (is (= 10 (count (quiz/candidates :mul 3))))))

(deftest pick-problem-test
  (testing "never repeats the previous problem when there is a choice"
    (let [prev (first (quiz/candidates :add 3))]
      (is (every? #(not= prev %)
                  (repeatedly 200 #(quiz/pick-problem :add 3 prev))))))
  (testing "a single possible problem may repeat"
    (let [only (first (quiz/candidates :sub 9))]
      (is (= only (quiz/pick-problem :sub 9 only))))))

(deftest answering-test
  (testing "correct two-digit answer"
    (let [s (apply-actions running [:digit-pressed "1"] [:digit-pressed "2"])]
      (is (= :correct (:feedback s)))
      (is (= {:correct 1 :total 1 :accuracy 100} (quiz/score (:attempts s))))
      (is (quiz/locked? s))))
  (testing "wrong answer moves to correction"
    (let [s (apply-actions running [:digit-pressed "1"] [:digit-pressed "3"])]
      (is (= :correction (:phase s)))
      (is (= :wrong (:feedback s)))
      (is (= 0 (:correct (quiz/score (:attempts s)))))))
  (testing "backspace edits the input"
    (is (= "1" (:input (apply-actions running
                                      [:digit-pressed "1"]
                                      [:backspace-pressed]
                                      [:digit-pressed "1"]
                                      [:backspace-pressed]
                                      [:digit-pressed "1"]))))
    (is (= "" (:input (apply-actions running [:backspace-pressed])))))
  (testing "input is ignored when not running"
    (is (= quiz/initial-state
           (apply-actions quiz/initial-state [:digit-pressed "1"])))))

(deftest round-lifecycle-test
  (let [counting (apply-actions quiz/initial-state [:button-pressed])]
    (is (= :countdown (:phase counting)))
    (is (= [[:after quiz/countdown-ms [:begin-play]]]
           (quiz/effects quiz/initial-state counting)))
    (is (= counting (apply-actions counting [:button-pressed]))
        "button is inert during the countdown")
    (let [play (apply-actions counting [:begin-play])]
      (is (= [[:ticker/start]] (quiz/effects counting play)))
      (is (some? (:problem play)))
      (testing "the clock runs out"
        (let [end (nth (iterate quiz/tick play) quiz/round-seconds)]
          (is (= :finished (:phase end)))
          (is (= 0 (:time-left end)))
          (is (= [[:ticker/stop]] (quiz/effects play end)))))
      (testing "a stale :advance after reset is ignored"
        (let [answered (assoc play :feedback :correct)
              reset (apply-actions answered [:button-pressed])]
          (is (= reset (apply-actions reset [:advance]))))))))
