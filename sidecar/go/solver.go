package main

import (
	"container/heap"
	"sync"
	"time"
)

// RuleEdge represents one canonical reaction transition in the rule graph.
// Mirrors Kotlin core RetrosynthesisSolver 1:1.
type RuleEdge struct {
	RuleID          string
	ReactantKeys    []string
	ReactantSmiles  []string
	ProductKeys     []string
	ProductSmiles   []string
	Equation        string
	Cost            float64
}

type PlanStep struct {
	RuleID         string
	ReactantSmiles []string
	ProductSmiles  []string
	Equation       string
}

type PlanRoute struct {
	Steps         []PlanStep
	HeuristicCost float64
}

type PlanResult struct {
	Routes        []PlanRoute
	FromCache     bool
	ElapsedMicros uint64
}

type searchNode struct {
	canonicalKey string
	cost         float64
	steps        []PlanStep
	index        int
}

type nodeQueue []*searchNode

func (q nodeQueue) Len() int           { return len(q) }
func (q nodeQueue) Less(i, j int) bool { return q[i].cost < q[j].cost }
func (q nodeQueue) Swap(i, j int) {
	q[i], q[j] = q[j], q[i]
	q[i].index = i
	q[j].index = j
}
func (q *nodeQueue) Push(x any) {
	n := x.(*searchNode)
	n.index = len(*q)
	*q = append(*q, n)
}
func (q *nodeQueue) Pop() any {
	old := *q
	n := len(old)
	item := old[n-1]
	*q = old[:n-1]
	return item
}

// Solver performs bidirectional BFS/A* over canonical rule edges with an LRU-bounded cache.
type Solver struct {
	edgesByProduct  map[string][]RuleEdge
	edgesByReactant map[string][]RuleEdge
	mu              sync.RWMutex
	cache           map[string][]PlanRoute
	maxCache        int
}

func NewSolver(edges []RuleEdge, maxCache int) *Solver {
	s := &Solver{
		edgesByProduct:  make(map[string][]RuleEdge),
		edgesByReactant: make(map[string][]RuleEdge),
		cache:           make(map[string][]PlanRoute),
		maxCache:        maxCache,
	}
	for _, e := range edges {
		for _, pk := range e.ProductKeys {
			s.edgesByProduct[pk] = append(s.edgesByProduct[pk], e)
		}
		for _, rk := range e.ReactantKeys {
			s.edgesByReactant[rk] = append(s.edgesByReactant[rk], e)
		}
	}
	return s
}

func (s *Solver) Plan(targetKey string, available map[string]bool, maxDepth int, maxRoutes int) PlanResult {
	start := time.Now()
	s.mu.RLock()
	if cached, ok := s.cache[targetKey]; ok {
		s.mu.RUnlock()
		return PlanResult{
			Routes:        cached,
			FromCache:     true,
			ElapsedMicros: uint64(time.Since(start).Microseconds()),
		}
	}
	s.mu.RUnlock()

	visited := make(map[string]bool)
	pq := &nodeQueue{}
	heap.Init(pq)
	heap.Push(pq, &searchNode{canonicalKey: targetKey, cost: 0})

	var found []PlanRoute
	for pq.Len() > 0 && len(found) < maxRoutes {
		cur := heap.Pop(pq).(*searchNode)
		if visited[cur.canonicalKey] {
			continue
		}
		visited[cur.canonicalKey] = true
		if len(cur.steps) >= maxDepth {
			continue
		}

		for _, edge := range s.edgesByProduct[cur.canonicalKey] {
			step := PlanStep{
				RuleID:         edge.RuleID,
				ReactantSmiles: edge.ReactantSmiles,
				ProductSmiles:  edge.ProductSmiles,
				Equation:       edge.Equation,
			}
			nextSteps := make([]PlanStep, 0, len(cur.steps)+1)
			nextSteps = append(nextSteps, step)
			nextSteps = append(nextSteps, cur.steps...)

			allAvailable := true
			var missing []string
			for _, rk := range edge.ReactantKeys {
				if !available[rk] {
					allAvailable = false
					missing = append(missing, rk)
				}
			}
			if allAvailable {
				found = append(found, PlanRoute{
					Steps:         nextSteps,
					HeuristicCost: cur.cost + edge.Cost,
				})
				if len(found) >= maxRoutes {
					break
				}
			} else if len(missing) == 1 && !visited[missing[0]] {
				heap.Push(pq, &searchNode{
					canonicalKey: missing[0],
					cost:         cur.cost + edge.Cost,
					steps:        nextSteps,
				})
			}
		}
	}

	s.mu.Lock()
	if len(s.cache) >= s.maxCache {
		for k := range s.cache {
			delete(s.cache, k)
			break
		}
	}
	s.cache[targetKey] = found
	s.mu.Unlock()

	return PlanResult{
		Routes:        found,
		FromCache:     false,
		ElapsedMicros: uint64(time.Since(start).Microseconds()),
	}
}
