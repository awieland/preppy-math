(ns mathfacts.core
  "The imperative shell: owns the state atom, interprets effects, and wires
  the DOM to the pure logic in mathfacts.quiz."
  (:require [clojure.walk :as walk]
            [replicant.dom :as r]
            [mathfacts.quiz :as quiz]
            [mathfacts.ui :as ui]))

(defonce store (atom quiz/initial-state))
(defonce ^:private ticker (atom nil))

(declare dispatch!)

;; ---------------------------------------------------------------------------
;; Effects (data produced by quiz/effects)

(defn- perform! [[effect & args]]
  (case effect
    :ticker/start (do (js/clearInterval @ticker)
                      (reset! ticker (js/setInterval #(dispatch! [[:tick]]) 1000)))
    :ticker/stop (do (js/clearInterval @ticker)
                     (reset! ticker nil))
    :after (let [[ms action] args]
             (js/setTimeout #(dispatch! [action]) ms))))

(defn dispatch!
  "Applies each action to the state, then performs whatever side effects that
  transition calls for."
  [actions]
  (doseq [action actions]
    (let [old @store
          new (quiz/handle-action old action)]
      (reset! store new)
      (run! perform! (quiz/effects old new)))))

;; ---------------------------------------------------------------------------
;; DOM events

(defn- resolve-placeholders
  "Replaces :event.target/value in an event handler's actions with the value
  of the element that fired the event."
  [{:replicant/keys [dom-event]} actions]
  (walk/postwalk
   (fn [x]
     (if (= :event.target/value x)
       (some-> dom-event .-target .-value)
       x))
   actions))

(defn- key->actions [k]
  (cond
    (re-matches #"[0-9]" (str k)) [[:digit-pressed k]]
    (= "Backspace" k) [[:backspace-pressed]]))

(defn- on-keydown [e]
  ;; Digits typed into a focused <select> are type-ahead, not answers.
  (when-not (instance? js/HTMLSelectElement (.-target e))
    (some-> (key->actions (.-key e)) dispatch!)))

;; ---------------------------------------------------------------------------
;; PWA

(defn- register-service-worker! []
  (when (and (not js/goog.DEBUG) (.-serviceWorker js/navigator))
    (-> (.register js/navigator.serviceWorker "service-worker.js")
        (.then (fn [reg]
                 (.addEventListener
                  reg "updatefound"
                  (fn []
                    (when-let [worker (.-installing reg)]
                      (.addEventListener
                       worker "statechange"
                       (fn []
                         (when (and (= "installed" (.-state worker))
                                    (.-controller js/navigator.serviceWorker))
                           (.reload js/location)))))))))
        (.catch #(js/console.error "Service worker registration failed:" %)))))

;; ---------------------------------------------------------------------------
;; Startup

(defn- render! [state]
  (r/render (js/document.getElementById "app") (ui/view state)))

(defn ^:dev/after-load reload! []
  (render! @store))

(defn init []
  (r/set-dispatch!
   (fn [replicant-data actions]
     (dispatch! (resolve-placeholders replicant-data actions))))
  (add-watch store ::render (fn [_ _ _ state] (render! state)))
  (.addEventListener js/document "keydown" on-keydown)
  (render! @store)
  (register-service-worker!))
